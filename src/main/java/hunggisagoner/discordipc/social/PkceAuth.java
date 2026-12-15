package hunggisagoner.discordipc.social;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * OAuth2 authorization-code flow with PKCE for public clients (no client secret), the same
 * mechanism the Discord Social SDK uses. The redirect goes to a loopback port, so
 * {@code http://127.0.0.1:<port>/callback} must be added under OAuth2 → Redirects in the developer portal.
 */
public final class PkceAuth {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final long clientId;
    private final int port;
    private final String scopes;

    public PkceAuth(long clientId, int port, String scopes) {
        this.clientId = clientId;
        this.port = port;
        this.scopes = scopes;
    }

    public String redirectUri() {
        return "http://127.0.0.1:" + port + "/callback";
    }

    /**
     * Runs the whole browser flow. Blocks until the user finished or the timeout elapsed.
     * @param openUrl called with the authorisation url so the caller can open the browser / show a link
     */
    public OAuthTokens authorize(Consumer<String> openUrl, long timeoutSeconds) throws DiscordApiException {
        String verifier = randomUrlSafe(64);
        String state = randomUrlSafe(24);
        String challenge = sha256Url(verifier);

        String url = "https://discord.com/oauth2/authorize"
            + "?client_id=" + clientId
            + "&response_type=code"
            + "&redirect_uri=" + enc(redirectUri())
            + "&scope=" + enc(scopes)
            + "&state=" + state
            + "&code_challenge=" + challenge
            + "&code_challenge_method=S256";

        try (ServerSocket server = new ServerSocket(port, 4, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(1000);
            openUrl.accept(url);

            long deadline = System.currentTimeMillis() + timeoutSeconds * 1000;
            while (System.currentTimeMillis() < deadline) {
                Socket s;
                try {
                    s = server.accept();
                } catch (SocketTimeoutException e) {
                    continue;
                }
                try (s) {
                    s.setSoTimeout(5000);
                    Map<String, String> q = readQuery(s);
                    if (q == null) continue; // favicon etc.
                    if (q.containsKey("error")) {
                        respond(s, "Authorization was cancelled. You can close this tab.");
                        throw new DiscordApiException(0, 0, "Authorization denied: " + q.get("error"));
                    }
                    if (!state.equals(q.get("state")) || q.get("code") == null) {
                        respond(s, "Invalid response. You can close this tab.");
                        continue;
                    }
                    respond(s, "PresenceCraft is now linked to Discord. You can close this tab and return to Minecraft.");
                    return exchange("authorization_code", "code", q.get("code"), verifier);
                } catch (IOException ignored) {}
            }
        } catch (IOException e) {
            throw new DiscordApiException(0, 0, "Cannot listen on port " + port + ": " + e.getMessage());
        }
        throw new DiscordApiException(0, 0, "Authorization timed out");
    }

    /** Refreshes an expired access token. */
    public OAuthTokens refresh(OAuthTokens old) throws DiscordApiException {
        if (old == null || old.refresh_token == null) throw new DiscordApiException(401, 0, "No refresh token");
        return exchange("refresh_token", "refresh_token", old.refresh_token, null);
    }

    private OAuthTokens exchange(String grant, String key, String value, String verifier) throws DiscordApiException {
        StringBuilder body = new StringBuilder()
            .append("client_id=").append(clientId)
            .append("&grant_type=").append(grant)
            .append('&').append(key).append('=').append(enc(value));
        if (verifier != null) {
            body.append("&redirect_uri=").append(enc(redirectUri()));
            body.append("&code_verifier=").append(enc(verifier));
        }

        JsonElement e = new DiscordHttp(() -> null).form("/oauth2/token", body.toString());
        if (e == null || !e.isJsonObject()) throw new DiscordApiException(0, 0, "Empty token response");
        JsonObject o = e.getAsJsonObject();

        OAuthTokens t = new OAuthTokens();
        t.access_token = o.get("access_token").getAsString();
        t.refresh_token = o.has("refresh_token") ? o.get("refresh_token").getAsString() : null;
        t.scope = o.has("scope") ? o.get("scope").getAsString() : scopes;
        t.expires_at = System.currentTimeMillis() / 1000 + (o.has("expires_in") ? o.get("expires_in").getAsLong() : 3600);
        return t;
    }

    // ------------------------------------------------------------ helpers

    private static Map<String, String> readQuery(Socket s) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        String line = r.readLine();
        if (line == null) return null;
        String[] parts = line.split(" ");
        if (parts.length < 2 || !parts[1].startsWith("/callback")) {
            respond(s, "Not found");
            return null;
        }
        Map<String, String> q = new HashMap<>();
        int i = parts[1].indexOf('?');
        if (i >= 0) {
            for (String kv : parts[1].substring(i + 1).split("&")) {
                int eq = kv.indexOf('=');
                if (eq > 0) q.put(dec(kv.substring(0, eq)), dec(kv.substring(eq + 1)));
            }
        }
        return q;
    }

    private static void respond(Socket s, String message) throws IOException {
        String html = "<!doctype html><meta charset=utf-8><title>PresenceCraft</title>"
            + "<body style=\"font-family:sans-serif;background:#0b5cff;color:#fff;display:grid;place-items:center;height:100vh;margin:0\">"
            + "<h2>" + message + "</h2></body>";
        byte[] b = html.getBytes(StandardCharsets.UTF_8);
        OutputStream out = s.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + b.length
            + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(b);
        out.flush();
    }

    private static String randomUrlSafe(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static String sha256Url(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(d);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String dec(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }
}
