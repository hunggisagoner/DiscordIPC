package hunggisagoner.discordipc.connection;

import com.google.gson.JsonObject;

import hunggisagoner.discordipc.Opcode;
import hunggisagoner.discordipc.Packet;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

public abstract class Connection {
    private static final String[] UNIX_TEMP_VARS = { "XDG_RUNTIME_DIR", "TMPDIR", "TMP", "TEMP" };
    /** Sub-folders used by sandboxed Discord builds (Flatpak / Snap). */
    private static final String[] UNIX_SUBDIRS = {
        "", "app/com.discordapp.Discord/", "app/com.discordapp.DiscordCanary/", "snap.discord/", "snap.discord-canary/"
    };

    protected final Consumer<Packet> callback;
    protected volatile boolean closed;

    protected Connection(Consumer<Packet> callback) {
        this.callback = callback;
    }

    public static Connection open(Consumer<Packet> callback) {
        String os = System.getProperty("os.name").toLowerCase();

        if (os.contains("win")) {
            for (int i = 0; i < 10; i++) {
                try {
                    return new WinConnection("\\\\.\\pipe\\discord-ipc-" + i, callback);
                } catch (IOException ignored) {}
            }
            return null;
        }

        Set<String> bases = new LinkedHashSet<>();
        for (String var : UNIX_TEMP_VARS) {
            String v = System.getenv(var);
            if (v != null && !v.isBlank()) bases.add(v.endsWith("/") ? v : v + "/");
        }
        bases.add("/tmp/");

        for (String base : bases) {
            for (String sub : UNIX_SUBDIRS) {
                for (int i = 0; i < 10; i++) {
                    try {
                        return new UnixConnection(base + sub + "discord-ipc-" + i, callback);
                    } catch (IOException ignored) {}
                }
            }
        }
        return null;
    }

    /** Sends a frame and returns the nonce that was attached to it. */
    public String write(Opcode opcode, JsonObject o) {
        String nonce;
        if (o.has("nonce")) {
            nonce = o.get("nonce").getAsString();
        } else {
            nonce = UUID.randomUUID().toString();
            o.addProperty("nonce", nonce);
        }

        byte[] d = o.toString().getBytes(StandardCharsets.UTF_8);
        ByteBuffer packet = ByteBuffer.allocate(d.length + 8);
        packet.putInt(Integer.reverseBytes(opcode.ordinal()));
        packet.putInt(Integer.reverseBytes(d.length));
        packet.put(d);

        packet.rewind();
        synchronized (this) {
            write(packet);
        }
        return nonce;
    }

    protected abstract void write(ByteBuffer buffer);

    public abstract void close();

    public boolean isClosed() {
        return closed;
    }

    /** Called by read threads when the pipe died on its own, so the owner can clean up and reconnect. */
    protected void fireLost(String reason) {
        if (closed) return;
        JsonObject o = new JsonObject();
        o.addProperty("code", -1);
        o.addProperty("message", reason);
        callback.accept(new Packet(Opcode.Close, o));
    }
}
