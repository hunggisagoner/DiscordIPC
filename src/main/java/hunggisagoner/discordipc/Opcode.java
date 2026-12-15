package hunggisagoner.discordipc;

public enum Opcode {
    Handshake,
    Frame,
    Close,
    Ping,
    Pong;

    private static final Opcode[] VALUES = values();

    /** @return the opcode for the wire value, or {@code null} when the value is unknown. */
    public static Opcode valueOf(int i) {
        return i >= 0 && i < VALUES.length ? VALUES[i] : null;
    }
}
