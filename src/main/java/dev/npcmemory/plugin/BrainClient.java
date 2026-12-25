package dev.npcmemory.plugin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Talks to npc-brain over HTTPS. The API key never lives in the plugin: it sends the license key
 * (pro_hosted) or the owner's own key (lite / pro_byo) in a header and nothing else.
 */
public final class BrainClient {

    public record Action(String type) {
    }

    public record ChatResult(int status, String reply, Action action, int remaining) {
    }

    public record SummarizeResult(int status, String summary, List<String> facts) {
    }

    public record LicenseResult(int status, int linesUsed, int linesLimit, String tier, String resetAt) {
    }

    private final NpcPlugin plugin;
    private final HttpClient http;

    public BrainClient(NpcPlugin plugin) {
        this.plugin = plugin;
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    public void close() {
        http.close();
    }

    public CompletableFuture<ChatResult> chat(JsonObject body) {
        return send("/v1/chat", body)
                .handle((resp, err) -> err != null ? new ChatResult(-1, null, null, -1) : parseChat(resp));
    }

    public CompletableFuture<SummarizeResult> summarize(JsonObject body) {
        return send("/v1/summarize", body)
                .handle((resp, err) -> err != null ? new SummarizeResult(-1, "", List.of()) : parseSummary(resp));
    }

    /** GET /v1/license, only meaningful when a hosted license key is configured. */
    public CompletableFuture<LicenseResult> license() {
        return sendGet("/v1/license")
                .handle((resp, err) -> err != null
                        ? new LicenseResult(-1, 0, -1, "", "")
                        : parseLicense(resp));
    }

    private CompletableFuture<HttpResponse<String>> send(String path, JsonObject body) {
        NpcConfig cfg = plugin.npcConfig();
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(cfg.backendUrl() + path))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "NpcMemory/0.1")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
            if (!cfg.licenseKey().isBlank()) {
                b.header("X-License-Key", cfg.licenseKey());
            } else if (!cfg.ownerKey().isBlank()) {
                b.header("X-Owner-Key", cfg.ownerKey());
            }
            return http.sendAsync(b.build(), HttpResponse.BodyHandlers.ofString());
        } catch (RuntimeException ex) {
            // bad URL in config and similar: behave like a network error
            return CompletableFuture.failedFuture(ex);
        }
    }

    private CompletableFuture<HttpResponse<String>> sendGet(String path) {
        NpcConfig cfg = plugin.npcConfig();
        if (cfg.licenseKey().isBlank()) {
            return CompletableFuture.failedFuture(new IllegalStateException("no license key"));
        }
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(cfg.backendUrl() + path))
                    .timeout(Duration.ofSeconds(8))
                    .header("User-Agent", "NpcMemory/0.1")
                    .header("X-License-Key", cfg.licenseKey())
                    .GET();
            return http.sendAsync(b.build(), HttpResponse.BodyHandlers.ofString());
        } catch (RuntimeException ex) {
            return CompletableFuture.failedFuture(ex);
        }
    }

    private static ChatResult parseChat(HttpResponse<String> resp) {
        return parseChatBody(resp.statusCode(), resp.body());
    }

    static ChatResult parseChatBody(int status, String body) {
        if (status != 200) return new ChatResult(status, null, null, -1);
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            String reply = o.has("reply") && !o.get("reply").isJsonNull() ? o.get("reply").getAsString() : "";
            Action action = null;
            JsonElement a = o.get("action");
            if (a != null && a.isJsonObject()) {
                JsonElement t = a.getAsJsonObject().get("type");
                if (t != null && !t.isJsonNull()) {
                    String type = t.getAsString();
                    if (ReplyParser.allowedAction(type)) action = new Action(type);
                }
            }
            int remaining = o.has("remaining") ? o.get("remaining").getAsInt() : -1;
            return new ChatResult(200, reply, action, remaining);
        } catch (RuntimeException ex) {
            return new ChatResult(-1, null, null, -1);
        }
    }

    private static SummarizeResult parseSummary(HttpResponse<String> resp) {
        return parseSummaryBody(resp.statusCode(), resp.body());
    }

    static SummarizeResult parseSummaryBody(int status, String body) {
        if (status != 200) return new SummarizeResult(status, "", List.of());
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            String summary = o.has("summary") && !o.get("summary").isJsonNull() ? o.get("summary").getAsString() : "";
            List<String> facts = new ArrayList<>();
            JsonElement f = o.get("facts");
            if (f != null && f.isJsonArray()) {
                JsonArray arr = f.getAsJsonArray();
                for (JsonElement el : arr) {
                    if (el != null && !el.isJsonNull()) facts.add(el.getAsString());
                }
            }
            return new SummarizeResult(200, summary, facts);
        } catch (RuntimeException ex) {
            return new SummarizeResult(-1, "", List.of());
        }
    }

    private static LicenseResult parseLicense(HttpResponse<String> resp) {
        return parseLicenseBody(resp.statusCode(), resp.body());
    }

    static LicenseResult parseLicenseBody(int status, String body) {
        if (status != 200) return new LicenseResult(status, 0, -1, "", "");
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            String tier = o.has("tier") && !o.get("tier").isJsonNull() ? o.get("tier").getAsString() : "";
            int used = o.has("lines_used") ? o.get("lines_used").getAsInt() : 0;
            int limit = o.has("lines_limit") ? o.get("lines_limit").getAsInt() : -1;
            String reset = o.has("reset_at") && !o.get("reset_at").isJsonNull()
                    ? o.get("reset_at").getAsString() : "";
            return new LicenseResult(200, used, limit, tier, reset);
        } catch (RuntimeException ex) {
            return new LicenseResult(-1, 0, -1, "", "");
        }
    }
}
