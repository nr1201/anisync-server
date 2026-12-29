package com.example.anisync_server.controller;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/videos")
public class VideoSearchController {

    @Value("${youtube.api.key:}")
    private String youtubeApiKey;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    // 以下皆為確定支援 CORS 投影進 Three.js 3D 虛擬放映廳的串流連結
    private static final List<Map<String, String>> CURATED_VIDEOS = List.of(
            Map.of(
                    "title", "《復仇者聯盟4：終局之戰 加碼重映》預告片 (HLS)",
                    "url", "/videos/playlist.m3u8",
                    "source", "內建片庫 (3D 影廳 HLS)",
                    "type", "hls"
            ),
            Map.of(
                    "title", "Big Buck Bunny 大雄兔 (Mux 官方 CORS 串流)",
                    "url", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
                    "source", "開源片庫 (3D 影廳 HLS)",
                    "type", "hls"
            ),
            Map.of(
                    "title", "Tears of Steel 鋼鐵之淚 (科幻動作短片 HLS)",
                    "url", "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8",
                    "source", "開源片庫 (3D 影廳 HLS)",
                    "type", "hls"
            )
    );

    @GetMapping("/search")
    public Map<String, Object> searchVideos(@RequestParam(defaultValue = "") String q) {
        String keyword = q.trim();
        List<Map<String, String>> results = new ArrayList<>();

        String lower = keyword.toLowerCase();
        for (Map<String, String> item : CURATED_VIDEOS) {
            if (lower.isEmpty()
                    || item.get("title").toLowerCase().contains(lower)
                    || item.get("source").toLowerCase().contains(lower)) {
                results.add(item);
            }
        }

        if (!keyword.isEmpty()) {
            if (youtubeApiKey != null && !youtubeApiKey.isBlank()) {
                results.addAll(searchYouTube(keyword));
            }
            results.addAll(searchInternetArchive(keyword));
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("query", keyword);
        response.put("count", results.size());
        response.put("videos", results);
        return response;
    }

    private List<Map<String, String>> searchYouTube(String keyword) {
        List<Map<String, String>> ytResults = new ArrayList<>();
        try {
            String apiUrl = "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&videoEmbeddable=true&maxResults=6&q="
                    + URLEncoder.encode(keyword, StandardCharsets.UTF_8)
                    + "&key=" + URLEncoder.encode(youtubeApiKey, StandardCharsets.UTF_8);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) return ytResults;

            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            JsonArray items = root.getAsJsonArray("items");
            for (JsonElement el : items) {
                JsonObject item = el.getAsJsonObject();
                String videoId = item.getAsJsonObject("id").get("videoId").getAsString();
                String title = item.getAsJsonObject("snippet").get("title").getAsString();
                ytResults.add(Map.of(
                        "title", title,
                        "url", "https://www.youtube.com/watch?v=" + videoId,
                        "source", "YouTube 搜尋 (同步模式)",
                        "type", "youtube"
                ));
            }
        } catch (Exception e) {
            System.err.println("[VideoSearch] YouTube 搜尋異常: " + e.getMessage());
        }
        return ytResults;
    }

    private List<Map<String, String>> searchInternetArchive(String keyword) {
        List<Map<String, String>> archiveResults = new ArrayList<>();
        try {
            String queryExpr = "(" + keyword + ") AND mediatype:(movies)";
            String searchUrl = "https://archive.org/advancedsearch.php?q="
                    + URLEncoder.encode(queryExpr, StandardCharsets.UTF_8)
                    + "&fl[]=identifier,title&rows=5&page=1&output=json";

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(searchUrl))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                return archiveResults;
            }

            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            JsonArray docs = root.getAsJsonObject("response").getAsJsonArray("docs");

            List<CompletableFuture<Map<String, String>>> futures = new ArrayList<>();
            for (JsonElement el : docs) {
                JsonObject doc = el.getAsJsonObject();
                if (!doc.has("identifier")) continue;
                String id = doc.get("identifier").getAsString();
                String title = doc.has("title") ? doc.get("title").getAsString() : id;

                futures.add(CompletableFuture.supplyAsync(() -> resolveArchiveMp4(id, title)));
            }

            for (CompletableFuture<Map<String, String>> f : futures) {
                try {
                    Map<String, String> resolved = f.get(5, TimeUnit.SECONDS);
                    if (resolved != null) {
                        archiveResults.add(resolved);
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception e) {
            System.err.println("[VideoSearch] Internet Archive 搜尋異常: " + e.getMessage());
        }
        return archiveResults;
    }

    private Map<String, String> resolveArchiveMp4(String identifier, String title) {
        try {
            String metaUrl = "https://archive.org/metadata/"
                    + URLEncoder.encode(identifier, StandardCharsets.UTF_8) + "/files";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(metaUrl))
                    .timeout(Duration.ofSeconds(4))
                    .GET()
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) return null;

            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            if (!root.has("result") || !root.get("result").isJsonArray()) return null;

            JsonArray files = root.getAsJsonArray("result");
            String mp4File = null;
            for (JsonElement el : files) {
                JsonObject f = el.getAsJsonObject();
                if (!f.has("name")) continue;
                String name = f.get("name").getAsString();
                if (name.toLowerCase().endsWith(".mp4")) {
                    mp4File = name;
                    break;
                }
            }
            if (mp4File == null) return null;

            String encodedFile = URLEncoder.encode(mp4File, StandardCharsets.UTF_8).replace("+", "%20");
            String directUrl = "https://archive.org/download/" + identifier + "/" + encodedFile;

            return Map.of(
                    "title", title,
                    "url", directUrl,
                    "source", "Archive.org 搜尋 (3D 影廳 MP4)",
                    "type", "mp4"
            );
        } catch (Exception e) {
            return null;
        }
    }
}
