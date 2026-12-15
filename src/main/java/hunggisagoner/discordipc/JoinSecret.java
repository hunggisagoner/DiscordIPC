package hunggisagoner.discordipc;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Helpers for building compact rich-presence secrets (max 128 chars) of the form {@code <tag>:<payload>}.
 * The payload is URL-safe base64 so it survives Discord's handling untouched.
 */
public final class JoinSecret {
    private JoinSecret() {}

    public static String encode(String tag, String payload) {
        return tag + ":" + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }

    /** @return the decoded payload, or null when the secret does not use {@code tag} */
    public static String decode(String tag, String secret) {
        if (secret == null || !secret.startsWith(tag + ":")) return null;
        try {
            return new String(Base64.getUrlDecoder().decode(secret.substring(tag.length() + 1)), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
