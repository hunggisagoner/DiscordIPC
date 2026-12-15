package hunggisagoner.discordipc.social;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * High level "social layer" for Java: OAuth2 login, current user, lobbies and lobby chat.
 * It uses Discord's public HTTP API, so it needs no native library.
 *
 * <p>Features of the native Social SDK that genuinely need the C++ runtime (voice calls,
 * the unified friends list, real-time presence) are not available here.</p>
 */
public final class SocialClient implements AutoCloseable {

    public interface Listener {
        default void onLogin(Lobby.Author user) {}
        default void onLogout() {}
        default void onLobbyJoined(Lobby lobby) {}
        default void onLobbyLeft(String lobbyId) {}
        default void onLobbyMessage(Lobby.Message message, boolean fromSelf) {}
        default void onError(String message) {}
    }

    public record Config(String scopes, int redirectPort, int pollSeconds) {
        public static Config defaults() { return new Config("identify sdk.social_layer", 53682, 3); }
    }

    private final PkceAuth auth;
    private final TokenStore store;
    private final Config config;
    private final DiscordHttp http;
    private final LobbyApi lobbies;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService pool = Executors.newScheduledThreadPool(2, r -> {
        Thread t = new Thread(r, "Discord Social");
        t.setDaemon(true);
        return t;
    });

    private final Object tokenLock = new Object();
    private OAuthTokens tokens;
    private volatile Lobby.Author self;
    private volatile Lobby lobby;
    private volatile ScheduledFuture<?> poller;
    private final Set<String> seen = new HashSet<>();
    private boolean firstPoll;

    public SocialClient(long clientId, Path tokenFile, Config config) {
        this.config = config;
        this.auth = new PkceAuth(clientId, config.redirectPort(), config.scopes());
        this.store = new TokenStore(tokenFile);
        this.tokens = store.load();
        Supplier<String> token = this::validAccessToken;
        this.http = DiscordHttp.bearer(token);
        this.lobbies = new LobbyApi(http);
    }

    public void addListener(Listener l) { listeners.add(l); }

    public void removeListener(Listener l) { listeners.remove(l); }

    public LobbyApi lobbies() { return lobbies; }

    public DiscordHttp http() { return http; }

    public boolean hasTokens() { synchronized (tokenLock) { return tokens != null; } }

    public Lobby.Author self() { return self; }

    public Lobby currentLobby() { return lobby; }

    // ------------------------------------------------------------ auth

    /** Restores a previous session from disk (refreshing if needed). Completes with the user or null. */
    public CompletableFuture<Lobby.Author> restore() {
        return async(() -> {
            if (!hasTokens()) return null;
            self = LobbyApi.currentUser(http);
            fire(l -> l.onLogin(self));
            return self;
        });
    }

    /** Opens the browser flow. {@code openUrl} must show or open the given link for the user. */
    public CompletableFuture<Lobby.Author> login(Consumer<String> openUrl) {
        return async(() -> {
            OAuthTokens t = auth.authorize(openUrl, 180);
            synchronized (tokenLock) {
                tokens = t;
                saveQuietly();
            }
            self = LobbyApi.currentUser(http);
            fire(l -> l.onLogin(self));
            return self;
        });
    }

    public void logout() {
        leaveLobbyQuietly();
        synchronized (tokenLock) {
            tokens = null;
            store.delete();
        }
        self = null;
        fire(Listener::onLogout);
    }

    private String validAccessToken() {
        synchronized (tokenLock) {
            if (tokens == null) return null;
            if (tokens.expiresWithin(60)) {
                try {
                    tokens = auth.refresh(tokens);
                    saveQuietly();
                } catch (DiscordApiException e) {
                    if (e.status == 400 || e.status == 401) {
                        tokens = null;
                        store.delete();
                    }
                    return null;
                }
            }
            return tokens.access_token;
        }
    }

    private void saveQuietly() {
        try {
            store.save(tokens);
        } catch (IOException ignored) {}
    }

    // ------------------------------------------------------------ lobbies

    /** Joins (or creates) the lobby for the given secret and starts polling its chat. */
    public CompletableFuture<Lobby> joinLobby(String secret, Map<String, String> lobbyMeta, Map<String, String> memberMeta) {
        return async(() -> {
            leaveLobbyQuietly();
            Lobby l = lobbies.createOrJoin(secret, lobbyMeta, memberMeta, 3600);
            lobby = l;
            synchronized (seen) {
                seen.clear();
                firstPoll = true;
            }
            startPolling();
            fire(x -> x.onLobbyJoined(l));
            return l;
        });
    }

    public CompletableFuture<Void> leaveLobby() {
        return async(() -> {
            leaveLobbyQuietly();
            return null;
        });
    }

    public CompletableFuture<Lobby.Message> sendMessage(String text) {
        return async(() -> {
            Lobby l = lobby;
            if (l == null) throw new DiscordApiException(0, 0, "Not in a lobby");
            Lobby.Message m = lobbies.sendMessage(l.id, text, null);
            if (m != null && m.id != null) {
                synchronized (seen) {
                    seen.add(m.id);
                }
            }
            return m;
        });
    }

    /** Refreshes the lobby member list. */
    public CompletableFuture<Lobby> refreshLobby() {
        return async(() -> {
            Lobby l = lobby;
            if (l == null) return null;
            // The user token cannot GET a lobby; keep the last snapshot when that is not permitted.
            try {
                Lobby fresh = http.request("GET", "/lobbies/" + l.id, null, Lobby.class);
                if (fresh != null) lobby = fresh;
            } catch (DiscordApiException ignored) {}
            return lobby;
        });
    }

    private void leaveLobbyQuietly() {
        Lobby l = lobby;
        ScheduledFuture<?> p = poller;
        if (p != null) p.cancel(false);
        poller = null;
        lobby = null;
        if (l != null) {
            try {
                lobbies.leave(l.id);
            } catch (DiscordApiException ignored) {}
            fire(x -> x.onLobbyLeft(l.id));
        }
    }

    private void startPolling() {
        int interval = Math.max(2, config.pollSeconds());
        poller = pool.scheduleWithFixedDelay(this::poll, interval, interval, TimeUnit.SECONDS);
    }

    private void poll() {
        Lobby l = lobby;
        if (l == null) return;
        try {
            Lobby.Message[] msgs = lobbies.getMessages(l.id, 50);
            // Discord returns newest first; deliver oldest first.
            for (int i = msgs.length - 1; i >= 0; i--) {
                Lobby.Message m = msgs[i];
                if (m.id == null) continue;
                boolean isNew;
                synchronized (seen) {
                    isNew = seen.add(m.id);
                }
                if (isNew && !firstPollNow()) {
                    boolean mine = self != null && m.author != null && self.id.equals(m.author.id);
                    if (!mine) fire(x -> x.onLobbyMessage(m, false));
                }
            }
            synchronized (seen) {
                firstPoll = false;
            }
        } catch (DiscordApiException e) {
            if (e.isUnauthorized()) fire(x -> x.onError("Discord session expired, please log in again"));
        }
    }

    private boolean firstPollNow() {
        synchronized (seen) {
            return firstPoll;
        }
    }

    // ------------------------------------------------------------ plumbing

    private interface Task<T> { T run() throws Exception; }

    private <T> CompletableFuture<T> async(Task<T> task) {
        CompletableFuture<T> f = new CompletableFuture<>();
        pool.execute(() -> {
            try {
                f.complete(task.run());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        return f;
    }

    private void fire(Consumer<Listener> c) {
        for (Listener l : listeners) {
            try {
                c.accept(l);
            } catch (Throwable t) {
                t.printStackTrace();
            }
        }
    }

    @Override
    public void close() {
        leaveLobbyQuietly();
        pool.shutdownNow();
    }
}
