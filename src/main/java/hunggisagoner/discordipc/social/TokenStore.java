package hunggisagoner.discordipc.social;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

/** Persists {@link OAuthTokens} as JSON. The file is restricted to the owner where the OS supports it. */
public final class TokenStore {
    private static final Gson GSON = new Gson();
    private final Path file;

    public TokenStore(Path file) { this.file = file; }

    public OAuthTokens load() {
        try {
            if (!Files.isRegularFile(file)) return null;
            OAuthTokens t = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), OAuthTokens.class);
            return t != null && t.access_token != null ? t : null;
        } catch (Exception e) {
            return null;
        }
    }

    public void save(OAuthTokens tokens) throws IOException {
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(tokens), StandardCharsets.UTF_8);
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException ignored) {}
    }

    public void delete() {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {}
    }
}
