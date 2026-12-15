package hunggisagoner.discordipc.social;

import java.util.List;
import java.util.Map;

/** A Discord Social SDK lobby as returned by the HTTP API. */
public class Lobby {
    public String id;
    public String application_id;
    public Map<String, String> metadata;
    public List<Member> members;
    public Object linked_channel;

    public int memberCount() { return members == null ? 0 : members.size(); }

    public static class Member {
        public String id;
        public Map<String, String> metadata;
        public int flags;
        public String additional_name;

        /** Permission to link / unlink a channel to the lobby ({@code 1 << 0}). */
        public static final int CAN_LINK_LOBBY = 1;
    }

    public static class Author {
        public String id;
        public String username;
        public String global_name;

        public String displayName() { return global_name != null ? global_name : username; }
    }

    public static class Message {
        public String id;
        public int type;
        public String content;
        public String lobby_id;
        public String channel_id;
        public Author author;
        public Map<String, String> metadata;
        public int flags;
    }

    public static class Invite {
        public String code;
    }
}
