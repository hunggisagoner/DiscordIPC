package hunggisagoner.discordipc;

/** A Discord user as reported by the local client over IPC. */
public class IPCUser {
    public String id;
    public String username;
    public String discriminator;
    public String global_name;
    public String avatar;
    public boolean bot;
    public String flags;
    public int premium_type;

    /** @return the display name, preferring the global name over the username. */
    public String displayName() {
        return global_name != null && !global_name.isBlank() ? global_name : username;
    }

    /** @return the CDN url of the avatar, or {@code null} if the user has none. */
    public String avatarUrl(int size) {
        if (id == null || avatar == null) return null;
        String ext = avatar.startsWith("a_") ? "gif" : "png";
        return "https://cdn.discordapp.com/avatars/" + id + "/" + avatar + "." + ext + "?size=" + size;
    }
}
