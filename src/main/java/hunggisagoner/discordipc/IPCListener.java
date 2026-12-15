package hunggisagoner.discordipc;

/**
 * Receives events from the local Discord client. All methods have empty defaults so
 * implementers only override what they need. Callbacks run on the IPC read thread.
 */
public interface IPCListener {
    /** The handshake finished; {@link DiscordIPC#getUser()} is now available. */
    default void onReady(IPCUser user) {}

    /** The connection was closed (by Discord, by an error, or by {@link DiscordIPC#stop()}). */
    default void onDisconnect(int code, String message) {}

    /** Discord reported an error for a command. */
    default void onError(int code, String message) {}

    /** The user clicked "Join" on our activity (or accepted an invite). */
    default void onActivityJoin(String joinSecret) {}

    /** The user clicked "Spectate" on our activity. */
    default void onActivitySpectate(String spectateSecret) {}

    /** Somebody pressed "Ask to join" on our activity. Reply with {@link DiscordIPC#respondToJoinRequest}. */
    default void onActivityJoinRequest(IPCUser requester) {}
}
