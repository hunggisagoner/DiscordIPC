package hunggisagoner.discordipc.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Map;

/**
 * Typed wrapper around the Discord lobby endpoints.
 * <p>Methods marked <b>[user]</b> need a {@link DiscordHttp#bearer bearer} client with the
 * {@code sdk.social_layer} scope; methods marked <b>[bot]</b> need a {@link DiscordHttp#bot bot} client.</p>
 */
public final class LobbyApi {
    private final DiscordHttp http;

    public LobbyApi(DiscordHttp http) { this.http = http; }

    /** [user] Joins the lobby identified by {@code secret}, creating it when it does not exist. */
    public Lobby createOrJoin(String secret, Map<String, String> lobbyMetadata, Map<String, String> memberMetadata,
                              Integer idleTimeoutSeconds) throws DiscordApiException {
        JsonObject o = new JsonObject();
        o.addProperty("secret", secret);
        if (lobbyMetadata != null) o.add("lobby_metadata", map(lobbyMetadata));
        if (memberMetadata != null) o.add("member_metadata", map(memberMetadata));
        if (idleTimeoutSeconds != null) o.addProperty("idle_timeout_seconds", idleTimeoutSeconds);
        return http.request("PUT", "/lobbies", o, Lobby.class);
    }

    /** [user] Leaves a lobby. */
    public void leave(String lobbyId) throws DiscordApiException {
        http.request("DELETE", "/lobbies/" + lobbyId + "/members/@me", null);
    }

    /** [user] Sends a message as the logged-in user (must be a member). */
    public Lobby.Message sendMessage(String lobbyId, String content, Map<String, String> metadata) throws DiscordApiException {
        JsonObject o = new JsonObject();
        o.addProperty("content", content);
        if (metadata != null) o.add("metadata", map(metadata));
        return http.request("POST", "/lobbies/" + lobbyId + "/messages", o, Lobby.Message.class);
    }

    /** [user] Fetches the most recent messages (1-200, newest data as returned by Discord). */
    public Lobby.Message[] getMessages(String lobbyId, int limit) throws DiscordApiException {
        Lobby.Message[] m = http.request("GET", "/lobbies/" + lobbyId + "/messages?limit=" + Math.max(1, Math.min(limit, 200)),
            null, Lobby.Message[].class);
        return m == null ? new Lobby.Message[0] : m;
    }

    /** [user] Links the lobby to a text channel (requires the CanLinkLobby member flag); null unlinks. */
    public Lobby linkChannel(String lobbyId, String channelIdOrNull) throws DiscordApiException {
        JsonObject o = new JsonObject();
        if (channelIdOrNull != null) o.addProperty("channel_id", channelIdOrNull);
        return http.request("PATCH", "/lobbies/" + lobbyId + "/channel-linking", o, Lobby.class);
    }

    /** [user] Creates a single-use, one-hour invite to the lobby's linked channel for the caller. */
    public Lobby.Invite createSelfInvite(String lobbyId) throws DiscordApiException {
        return http.request("POST", "/lobbies/" + lobbyId + "/members/@me/invites", null, Lobby.Invite.class);
    }

    // ------------------------------------------------------------ bot-side

    /** [bot] Creates a lobby, optionally adding members up front (max 25). */
    public Lobby create(Map<String, String> metadata, List<String> memberIds, Integer idleTimeoutSeconds) throws DiscordApiException {
        JsonObject o = new JsonObject();
        if (metadata != null) o.add("metadata", map(metadata));
        if (memberIds != null && !memberIds.isEmpty()) o.add("members", members(memberIds));
        if (idleTimeoutSeconds != null) o.addProperty("idle_timeout_seconds", idleTimeoutSeconds);
        return http.request("POST", "/lobbies", o, Lobby.class);
    }

    /** [bot] Fetches a lobby. */
    public Lobby get(String lobbyId) throws DiscordApiException {
        return http.request("GET", "/lobbies/" + lobbyId, null, Lobby.class);
    }

    /** [bot] Overwrites the lobby metadata. */
    public Lobby setMetadata(String lobbyId, Map<String, String> metadata) throws DiscordApiException {
        JsonObject o = new JsonObject();
        o.add("metadata", map(metadata));
        return http.request("PATCH", "/lobbies/" + lobbyId, o, Lobby.class);
    }

    /** [bot] Deletes a lobby (idempotent). */
    public void delete(String lobbyId) throws DiscordApiException {
        http.request("DELETE", "/lobbies/" + lobbyId, null);
    }

    /** [bot] Adds a member or updates the existing one. */
    public void addMember(String lobbyId, String userId, Map<String, String> metadata, int flags) throws DiscordApiException {
        JsonObject o = new JsonObject();
        if (metadata != null) o.add("metadata", map(metadata));
        o.addProperty("flags", flags);
        http.request("PUT", "/lobbies/" + lobbyId + "/members/" + userId, o);
    }

    /** [bot] Removes a member (no-op if they are not in the lobby). */
    public void removeMember(String lobbyId, String userId) throws DiscordApiException {
        http.request("DELETE", "/lobbies/" + lobbyId + "/members/" + userId, null);
    }

    /** [bot] Creates a one-hour invite for the given user; the lobby needs a linked channel. */
    public Lobby.Invite createInvite(String lobbyId, String userId) throws DiscordApiException {
        return http.request("POST", "/lobbies/" + lobbyId + "/members/" + userId + "/invites", null, Lobby.Invite.class);
    }

    /** [bot] Attaches moderation metadata (max 5 keys) to a lobby message. */
    public void setModerationMetadata(String lobbyId, String messageId, Map<String, String> metadata) throws DiscordApiException {
        http.request("PUT", "/lobbies/" + lobbyId + "/messages/" + messageId + "/moderation-metadata", map(metadata));
    }

    private static JsonObject map(Map<String, String> m) {
        JsonObject o = new JsonObject();
        m.forEach(o::addProperty);
        return o;
    }

    private static JsonArray members(List<String> ids) {
        JsonArray a = new JsonArray();
        for (String id : ids) {
            JsonObject m = new JsonObject();
            m.addProperty("id", id);
            a.add(m);
        }
        return a;
    }

    /** Parses {@code GET /users/@me}. */
    public static Lobby.Author currentUser(DiscordHttp bearer) throws DiscordApiException {
        JsonElement e = bearer.request("GET", "/users/@me", null);
        return e == null ? null : new com.google.gson.Gson().fromJson(e, Lobby.Author.class);
    }
}
