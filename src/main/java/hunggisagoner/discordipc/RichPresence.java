package hunggisagoner.discordipc;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * A full rich presence payload: text, images, timestamps, party, join/spectate secrets and buttons.
 * Strings are sanitised to Discord's limits when the payload is serialised.
 */
public class RichPresence {
    private static final int TEXT_MAX = 128;

    private String details;
    private String state;

    private ActivityType type;
    private StatusDisplayType statusDisplayType;
    private Boolean instance;

    private Assets assets;
    private Timestamps timestamps;
    public Party party;
    private Secrets secrets;
    private final List<Button> buttons = new ArrayList<>(2);

    // ---- text ----

    public RichPresence setDetails(String details) { this.details = details; return this; }

    public RichPresence setState(String state) { this.state = state; return this; }

    public RichPresence setType(ActivityType type) { this.type = type; return this; }

    public RichPresence setStatusDisplayType(StatusDisplayType type) { this.statusDisplayType = type; return this; }

    public RichPresence setInstance(boolean instance) { this.instance = instance; return this; }

    // ---- images ----

    public RichPresence setLargeImage(String key, String text) {
        if (assets == null) assets = new Assets();
        assets.large_image = key;
        assets.large_text = text;
        return this;
    }

    public RichPresence setSmallImage(String key, String text) {
        if (assets == null) assets = new Assets();
        assets.small_image = key;
        assets.small_text = text;
        return this;
    }

    // ---- timestamps ----

    public RichPresence setStart(long epochSeconds) {
        if (timestamps == null) timestamps = new Timestamps();
        timestamps.start = epochSeconds;
        return this;
    }

    public RichPresence setEnd(long epochSeconds) {
        if (timestamps == null) timestamps = new Timestamps();
        timestamps.end = epochSeconds;
        return this;
    }

    public RichPresence clearTimestamps() { timestamps = null; return this; }

    // ---- party / secrets ----

    public RichPresence setParty(String id, int size, int max) {
        this.party = id == null ? null : new Party(id, size, max);
        return this;
    }

    /** Secrets enable the Join / Spectate / Ask-to-join buttons. A party id is required for Join. */
    public RichPresence setSecrets(String join, String spectate, String match) {
        if (join == null && spectate == null && match == null) {
            secrets = null;
        } else {
            secrets = new Secrets(join, spectate, match);
        }
        return this;
    }

    // ---- buttons ----

    /** Adds a link button. Discord shows at most two; extra buttons are ignored. */
    public RichPresence addButton(String label, String url) {
        if (label != null && url != null && buttons.size() < 2) buttons.add(new Button(label, url));
        return this;
    }

    public RichPresence clearButtons() { buttons.clear(); return this; }

    // ---- serialisation ----

    public JsonObject toJson() {
        JsonObject o = new JsonObject();

        if (type != null) o.addProperty("type", type.id);
        if (statusDisplayType != null) o.addProperty("status_display_type", statusDisplayType.id);

        put(o, "details", details);
        put(o, "state", state);

        if (assets != null) {
            JsonObject a = new JsonObject();
            put(a, "large_image", assets.large_image, 300);
            put(a, "large_text", assets.large_text);
            put(a, "small_image", assets.small_image, 300);
            put(a, "small_text", assets.small_text);
            if (a.size() > 0) o.add("assets", a);
        }

        if (timestamps != null) {
            JsonObject t = new JsonObject();
            if (timestamps.start != null) t.addProperty("start", timestamps.start);
            if (timestamps.end != null) t.addProperty("end", timestamps.end);
            if (t.size() > 0) o.add("timestamps", t);
        }

        if (party != null) {
            JsonObject p = new JsonObject();
            put(p, "id", party.id);
            if (party.max > 0) {
                JsonArray size = new JsonArray();
                size.add(Math.max(1, Math.min(party.size, party.max)));
                size.add(party.max);
                p.add("size", size);
            } else if (party.size > 0) {
                // Discord requires a max; fall back to current size so the party count still renders.
                JsonArray size = new JsonArray();
                size.add(party.size);
                size.add(party.size);
                p.add("size", size);
            }
            o.add("party", p);
        }

        if (secrets != null) {
            JsonObject s = new JsonObject();
            put(s, "join", secrets.join, 128);
            put(s, "spectate", secrets.spectate, 128);
            put(s, "match", secrets.match, 128);
            if (s.size() > 0) o.add("secrets", s);
        }

        if (instance != null) o.addProperty("instance", instance);

        if (!buttons.isEmpty()) {
            JsonArray arr = new JsonArray();
            for (Button b : buttons) {
                JsonObject bo = new JsonObject();
                bo.addProperty("label", clip(b.label, 32));
                bo.addProperty("url", clip(b.url, 512));
                arr.add(bo);
            }
            o.add("buttons", arr);
        }

        return o;
    }

    private static void put(JsonObject o, String key, String value) {
        put(o, key, value, TEXT_MAX);
    }

    private static void put(JsonObject o, String key, String value, int max) {
        if (value == null) return;
        value = value.strip();
        if (value.isEmpty()) return;
        // Discord rejects 1-character strings; pad with a zero-width-free space-free approach.
        if (value.length() < 2 && !key.endsWith("image")) value = value + "​";
        o.addProperty(key, clip(value, max));
    }

    private static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    // ---- nested types ----

    public static class Assets {
        public String large_image, large_text;
        public String small_image, small_text;
    }

    public static class Timestamps {
        public Long start;
        public Long end;
    }

    public static class Party {
        public String id;
        public int size;
        public int max;

        public Party(String id, int size, int max) {
            this.id = id;
            this.size = size;
            this.max = max;
        }
    }

    public static class Secrets {
        public String join, spectate, match;

        public Secrets(String join, String spectate, String match) {
            this.join = join;
            this.spectate = spectate;
            this.match = match;
        }
    }

    public static class Button {
        public String label, url;

        public Button(String label, String url) {
            this.label = label;
            this.url = url;
        }
    }
}
