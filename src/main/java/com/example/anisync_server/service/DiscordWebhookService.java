package com.example.anisync_server.service;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class DiscordWebhookService {

    @Value("${discord.webhook.url:}")
    private String webhookUrl;

    @Value("${discord.feedback.webhook.url:}")
    private String feedbackWebhookUrl;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Map<String, Long> roomCooldownMap = new ConcurrentHashMap<>();

    public boolean notifyRoomOpened(String roomId, String nickname, String movieTitle, boolean isAutoJoin) {
        long now = System.currentTimeMillis();
        long cooldownMs = isAutoJoin ? 180_000L : 30_000L; // 自動開房通知冷卻3分鐘，手動揪團冷卻30秒
        String key = roomId + (isAutoJoin ? "_auto" : "_manual");

        Long lastTime = roomCooldownMap.get(key);
        if (lastTime != null && (now - lastTime) < cooldownMs) {
            return false;
        }
        roomCooldownMap.put(key, now);

        JsonObject embed = new JsonObject();
        embed.addProperty("title", isAutoJoin ? "🎬 虛擬放映室開張囉！" : "📣 同好揪團看片通知！");
        embed.addProperty("description", String.format("**%s** 正在 **%s 號放映室** 觀影，快一起進來同步聊天吧！", nickname, roomId));
        embed.addProperty("color", 5763719); // 綠色

        JsonArray fields = new JsonArray();
        fields.add(createField("📍 放映室房號", roomId, true));
        fields.add(createField("🎞️ 當前片單", (movieTitle != null && !movieTitle.isBlank()) ? movieTitle : "預設電影預告片", true));
        fields.add(createField("🔗 立即加入", "https://anisync-server-ls1e.onrender.com", false));
        embed.add("fields", fields);

        JsonObject footer = new JsonObject();
        footer.addProperty("text", "AniSync 3D 虛擬放映室即時通知");
        embed.add("footer", footer);

        sendEmbedAsync(webhookUrl, "AniSync 放映小幫手", embed, isAutoJoin);
        return true;
    }

    public void sendFeedbackEmbed(String roomId, String nickname, int rating, String highlights, String wishMovie) {
        String targetUrl = (feedbackWebhookUrl != null && !feedbackWebhookUrl.isBlank())
                ? feedbackWebhookUrl
                : webhookUrl;

        JsonObject embed = new JsonObject();
        embed.addProperty("title", "⭐ 收到一筆新的觀影滿意度評價！");
        embed.addProperty("color", 3447003); // 藍色

        JsonArray fields = new JsonArray();
        fields.add(createField("👤 觀眾暱稱（房號 " + (roomId != null ? roomId : "-") + "）", nickname, true));
        fields.add(createField("🌟 滿意度評分", rating + " / 5 分", true));
        fields.add(createField("📌 最有感的部分", highlights, false));
        fields.add(createField("📝 許願片名或建議", wishMovie, false));
        embed.add("fields", fields);

        JsonObject footer = new JsonObject();
        footer.addProperty("text", "AniSync 平台直連評價回饋");
        embed.add("footer", footer);

        sendEmbedAsync(targetUrl, "AniSync 評價小幫手", embed);
    }

    private JsonObject createField(String name, String value, boolean inline) {
        JsonObject field = new JsonObject();
        field.addProperty("name", name);
        field.addProperty("value", (value == null || value.isBlank()) ? "未填寫" : value);
        field.addProperty("inline", inline);
        return field;
    }

    private void sendEmbedAsync(String targetUrl, String username, JsonObject embed) {
        sendEmbedAsync(targetUrl, username, embed, false);
    }

    private void sendEmbedAsync(String targetUrl, String username, JsonObject embed, boolean silent) {
        if (targetUrl == null || targetUrl.isBlank()) {
            System.out.println("[DiscordWebhook] 尚未設定 Webhook URL，略過推播");
            return;
        }

        JsonObject payload = new JsonObject();
        payload.addProperty("username", username);
        if (silent) payload.addProperty("flags", 4096);
        JsonArray embeds = new JsonArray();
        embeds.add(embed);
        payload.add("embeds", embeds);

        executor.submit(() -> sendWithRetry(targetUrl, payload.toString(), 3));
    }

    private void sendWithRetry(String targetUrl, String jsonBody, int maxRetries) {
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(targetUrl))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                        .build();

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();

                if (status >= 200 && status < 300) {
                    return;
                } else if (status == 429) {
                    long waitMs = response.headers().firstValue("Retry-After")
                            .map(val -> (long) (Double.parseDouble(val) * 1000) + 250)
                            .orElse(2000L * attempt);
                    System.out.println("[DiscordWebhook] 觸發 429 限流，等待 " + waitMs + "ms 後重試...");
                    Thread.sleep(waitMs);
                } else {
                    System.err.println("[DiscordWebhook] 發送失敗，狀態碼: " + status + ", 回應: " + response.body());
                    return;
                }
            } catch (Exception e) {
                System.err.println("[DiscordWebhook] 例外 (第 " + attempt + " 次): " + e.getMessage());
            }
        }
    }
}
