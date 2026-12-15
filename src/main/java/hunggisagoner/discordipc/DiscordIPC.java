package hunggisagoner.discordipc;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import hunggisagoner.discordipc.connection.Connection;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Pure Java client for the locally running Discord instance (rich presence over IPC).
 * Supports activities with party / secrets / buttons, join + spectate + ask-to-join events,
 * generic commands with callbacks, rate limiting and de-duplication of activity updates.
 */
public final class DiscordIPC {
    private static final Gson GSON = new Gson();
    /** Discord allows 5 activity updates per 20 seconds; stay safely below that. */
    private static final long MIN_ACTIVITY_INTERVAL_MS = 4_000;

    private static final Object LOCK = new Object();
    private static final List<IPCListener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Map<String, Consumer<JsonObject>> PENDING = new ConcurrentHashMap<>();
    private static final ScheduledExecutorService SCHEDULER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Discord IPC - Scheduler");
        t.setDaemon(true);
        return t;
    });

    private static BiConsumer<Integer, String> onError = DiscordIPC::defaultErrorCallback;

    private static Connection c;
    private static Runnable onReady;
    private static boolean ready;

    private static JsonObject queuedActivity;
    private static boolean activityQueued;
    private static String lastSentActivity;
    private static long lastSendTime;
    private static boolean flushScheduled;

    private static volatile IPCUser user;

    private DiscordIPC() {}

    /** Sets the error callback (kept for backwards compatibility; prefer {@link #addListener}). */
    public static void setOnError(BiConsumer<Integer, String> onError) {
        DiscordIPC.onError = onError;
    }

    public static void addListener(IPCListener listener) { LISTENERS.add(listener); }

    public static void removeListener(IPCListener listener) { LISTENERS.remove(listener); }

    /**
     * Tries to open a connection to a locally running Discord instance.
     * @param appId   the application id to use
     * @param onReady called on a successful handshake; from then on {@link #getUser()} is non-null until {@link #stop()}
     * @return true if a connection was opened (the handshake completes asynchronously)
     */
    public static boolean start(long appId, Runnable onReady) {
        synchronized (LOCK) {
            if (c != null) return true;

            c = Connection.open(DiscordIPC::onPacket);
            if (c == null) return false;

            DiscordIPC.onReady = onReady;

            JsonObject o = new JsonObject();
            o.addProperty("v", 1);
            o.addProperty("client_id", Long.toString(appId));
            c.write(Opcode.Handshake, o);
            return true;
        }
    }

    /** @return true if a pipe to Discord is open (the handshake may still be pending) */
    public static boolean isConnected() {
        synchronized (LOCK) {
            return c != null;
        }
    }

    /** @return true once Discord confirmed the handshake */
    public static boolean isReady() {
        synchronized (LOCK) {
            return c != null && ready;
        }
    }

    /** @return the user that is logged in in the connected Discord instance */
    public static IPCUser getUser() {
        return user;
    }

    // ---------------------------------------------------------------- activity

    /** Sets the account's activity. Identical consecutive payloads are dropped. */
    public static void setActivity(RichPresence presence) {
        synchronized (LOCK) {
            if (c == null) return;
            queuedActivity = presence == null ? null : presence.toJson();
            activityQueued = true;
            if (ready) flushActivity();
        }
    }

    /** Removes the activity from the user's profile. */
    public static void clearActivity() {
        setActivity(null);
    }

    private static void flushActivity() {
        // caller holds LOCK
        if (!activityQueued || c == null) return;

        String key = queuedActivity == null ? "" : queuedActivity.toString();
        if (key.equals(lastSentActivity)) {
            activityQueued = false;
            return;
        }

        long wait = lastSendTime + MIN_ACTIVITY_INTERVAL_MS - System.currentTimeMillis();
        if (wait > 0) {
            if (!flushScheduled) {
                flushScheduled = true;
                SCHEDULER.schedule(() -> {
                    synchronized (LOCK) {
                        flushScheduled = false;
                        if (ready) flushActivity();
                    }
                }, wait, TimeUnit.MILLISECONDS);
            }
            return;
        }

        JsonObject args = new JsonObject();
        args.addProperty("pid", getPID());
        if (queuedActivity != null) args.add("activity", queuedActivity);

        JsonObject o = new JsonObject();
        o.addProperty("cmd", "SET_ACTIVITY");
        o.add("args", args);

        c.write(Opcode.Frame, o);
        lastSentActivity = key;
        lastSendTime = System.currentTimeMillis();
        activityQueued = false;
    }

    // ---------------------------------------------------------------- commands / events

    /**
     * Sends an arbitrary RPC command.
     * @param callback receives the full response frame (check {@code evt == "ERROR"}), may be null
     */
    public static void sendCommand(String cmd, JsonObject args, Consumer<JsonObject> callback) {
        synchronized (LOCK) {
            if (c == null) return;
            JsonObject o = new JsonObject();
            o.addProperty("cmd", cmd);
            o.add("args", args == null ? new JsonObject() : args);
            String nonce = java.util.UUID.randomUUID().toString();
            o.addProperty("nonce", nonce);
            if (callback != null) PENDING.put(nonce, callback);
            c.write(Opcode.Frame, o);
        }
    }

    /** Subscribes to an RPC event such as {@code ACTIVITY_JOIN}. Called automatically for join/spectate/ask-to-join. */
    public static void subscribe(String event) {
        synchronized (LOCK) {
            if (c == null) return;
            JsonObject o = new JsonObject();
            o.addProperty("cmd", "SUBSCRIBE");
            o.addProperty("evt", event);
            o.add("args", new JsonObject());
            c.write(Opcode.Frame, o);
        }
    }

    /**
     * Answers an "Ask to join" request.
     * @param accept true sends the join invite to the requester, false dismisses the request
     */
    public static void respondToJoinRequest(String userId, boolean accept) {
        JsonObject args = new JsonObject();
        args.addProperty("user_id", userId);
        sendCommand(accept ? "SEND_ACTIVITY_JOIN_INVITE" : "CLOSE_ACTIVITY_REQUEST", args, null);
    }

    // ---------------------------------------------------------------- lifecycle

    /** Closes the connection to the locally running Discord instance if it is open. */
    public static void stop() {
        stop(0, "stopped");
    }

    private static void stop(int code, String message) {
        boolean wasOpen;
        synchronized (LOCK) {
            wasOpen = c != null;
            if (wasOpen) {
                c.close();
                c = null;
            }
            onReady = null;
            ready = false;
            queuedActivity = null;
            activityQueued = false;
            lastSentActivity = null;
            lastSendTime = 0;
            flushScheduled = false;
            user = null;
            PENDING.clear();
        }
        if (wasOpen) {
            for (IPCListener l : LISTENERS) safe(() -> l.onDisconnect(code, message));
        }
    }

    // ---------------------------------------------------------------- packets

    private static void onPacket(Packet packet) {
        JsonObject data = packet.data();

        switch (packet.opcode()) {
            case Close -> {
                int code = data.has("code") ? data.get("code").getAsInt() : -1;
                String message = data.has("message") ? data.get("message").getAsString() : "closed";
                // A real close from Discord is an error worth reporting; a lost pipe (-1) is just a disconnect.
                if (code != -1) reportError(code, message);
                stop(code, message);
            }
            case Ping -> {
                synchronized (LOCK) {
                    if (c != null) c.write(Opcode.Pong, data);
                }
            }
            case Frame -> onFrame(data);
            default -> {}
        }
    }

    private static void onFrame(JsonObject data) {
        String evt = str(data, "evt");
        String cmd = str(data, "cmd");

        if ("ERROR".equals(evt)) {
            JsonObject d = data.getAsJsonObject("data");
            int code = d != null && d.has("code") ? d.get("code").getAsInt() : -1;
            String msg = d != null && d.has("message") ? d.get("message").getAsString() : "unknown error";
            reportError(code, msg);
            complete(data);
            return;
        }

        if ("DISPATCH".equals(cmd)) {
            JsonObject d = data.has("data") && data.get("data").isJsonObject() ? data.getAsJsonObject("data") : new JsonObject();
            switch (evt == null ? "" : evt) {
                case "READY" -> handleReady(d);
                case "ACTIVITY_JOIN" -> {
                    String secret = str(d, "secret");
                    for (IPCListener l : LISTENERS) safe(() -> l.onActivityJoin(secret));
                }
                case "ACTIVITY_SPECTATE" -> {
                    String secret = str(d, "secret");
                    for (IPCListener l : LISTENERS) safe(() -> l.onActivitySpectate(secret));
                }
                case "ACTIVITY_JOIN_REQUEST" -> {
                    IPCUser requester = d.has("user") ? GSON.fromJson(d.get("user"), IPCUser.class) : null;
                    if (requester != null) for (IPCListener l : LISTENERS) safe(() -> l.onActivityJoinRequest(requester));
                }
                default -> {}
            }
            return;
        }

        complete(data);
    }

    private static void handleReady(JsonObject d) {
        Runnable ready0;
        IPCUser u = null;
        JsonElement ue = d.get("user");
        if (ue != null && ue.isJsonObject()) u = GSON.fromJson(ue, IPCUser.class);

        synchronized (LOCK) {
            if (c == null) return;
            user = u;
            ready = true;
            ready0 = onReady;
        }

        subscribe("ACTIVITY_JOIN");
        subscribe("ACTIVITY_SPECTATE");
        subscribe("ACTIVITY_JOIN_REQUEST");

        if (ready0 != null) safe(ready0);
        final IPCUser fu = u;
        for (IPCListener l : LISTENERS) safe(() -> l.onReady(fu));

        synchronized (LOCK) {
            if (activityQueued) flushActivity();
        }
    }

    private static void complete(JsonObject frame) {
        String nonce = str(frame, "nonce");
        if (nonce == null) return;
        Consumer<JsonObject> cb = PENDING.remove(nonce);
        if (cb != null) safe(() -> cb.accept(frame));
    }

    private static void reportError(int code, String message) {
        if (onError != null) onError.accept(code, message);
        for (IPCListener l : LISTENERS) safe(() -> l.onError(code, message));
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    private static void safe(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    private static int getPID() {
        String pr = ManagementFactory.getRuntimeMXBean().getName();
        return Integer.parseInt(pr.substring(0, pr.indexOf('@')));
    }

    private static void defaultErrorCallback(int code, String message) {
        System.err.println("Discord IPC error " + code + " with message: " + message);
    }
}
