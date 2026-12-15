package hunggisagoner.discordipc.social;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Supplier;

/** Minimal Discord REST client with rate-limit handling. */
public final class DiscordHttp {
    public static final String BASE = "https://discord.com/api/v10";
    private static final Gson GSON = new Gson();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final int MAX_RETRIES = 3;

    private final Supplier<String> authorization;

    /** @param authorization supplies the full {@code Authorization} header ("Bearer x" / "Bot x"), or null for none */
    public DiscordHttp(Supplier<String> authorization) {
        this.authorization = authorization;
    }

    public static DiscordHttp bearer(Supplier<String> accessToken) {
        return new DiscordHttp(() -> {
            String t = accessToken.get();
            return t == null ? null : "Bearer " + t;
        });
    }

    public static DiscordHttp bot(String botToken) {
        return new DiscordHttp(() -> "Bot " + botToken);
    }

    public JsonElement request(String method, String path, Object body) throws DiscordApiException {
        String json = body == null ? null : (body instanceof JsonElement je ? je.toString() : GSON.toJson(body));
        return send(method, path, json, "application/json");
    }

    public <T> T request(String method, String path, Object body, Class<T> type) throws DiscordApiException {
        JsonElement e = request(method, path, body);
        return e == null || e.isJsonNull() ? null : GSON.fromJson(e, type);
    }

    /** Sends an {@code application/x-www-form-urlencoded} request (used by the OAuth2 token endpoint). */
    public JsonElement form(String path, String formBody) throws DiscordApiException {
        return send("POST", path, formBody, "application/x-www-form-urlencoded");
    }

    private JsonElement send(String method, String path, String body, String contentType) throws DiscordApiException {
        for (int attempt = 0; ; attempt++) {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(BASE + path))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "DiscordBot (https://github.com/hunggisagoner/PresenceCraft, 1.1)")
                .header("Accept", "application/json");

            String auth = authorization == null ? null : authorization.get();
            if (auth != null) b.header("Authorization", auth);

            if (body != null) {
                b.header("Content-Type", contentType);
                b.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            } else {
                b.method(method, HttpRequest.BodyPublishers.noBody());
            }

            HttpResponse<String> res;
            try {
                res = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new DiscordApiException(0, 0, "Network error: " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new DiscordApiException(0, 0, "Interrupted");
            }

            int status = res.statusCode();
            String text = res.body() == null ? "" : res.body();

            if (status == 429 && attempt < MAX_RETRIES) {
                double retry = res.headers().firstValue("Retry-After").map(Double::parseDouble).orElse(1.0);
                try {
                    JsonObject o = JsonParser.parseString(text).getAsJsonObject();
                    if (o.has("retry_after")) retry = o.get("retry_after").getAsDouble();
                } catch (Exception ignored) {}
                try {
                    Thread.sleep((long) (Math.min(retry, 10.0) * 1000) + 50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new DiscordApiException(0, 0, "Interrupted");
                }
                continue;
            }

            if (status >= 200 && status < 300) {
                if (text.isBlank()) return null;
                try {
                    return JsonParser.parseString(text);
                } catch (Exception e) {
                    throw new DiscordApiException(status, 0, "Invalid JSON from Discord");
                }
            }

            int code = 0;
            String message = "HTTP " + status;
            try {
                JsonObject o = JsonParser.parseString(text).getAsJsonObject();
                if (o.has("code") && o.get("code").isJsonPrimitive()) code = o.get("code").getAsInt();
                if (o.has("message")) message = o.get("message").getAsString();
                else if (o.has("error_description")) message = o.get("error_description").getAsString();
                else if (o.has("error")) message = o.get("error").getAsString();
            } catch (Exception ignored) {}
            throw new DiscordApiException(status, code, message);
        }
    }
}
