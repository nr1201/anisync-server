package com.example.anisync_server.controller;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.InputStream;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/videos")
public class VideoSearchController {

    @Value("${youtube.api.key:}")
    private String youtubeApiKey;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final Pattern M3U8_URI_ATTR = Pattern.compile("URI=\"([^\"]+)\"");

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

    @GetMapping("/youtube-title")
    public ResponseEntity<Map<String, String>> getYoutubeTitle(@RequestParam String url) {
        String fallback = "YouTube 同步影片";
        try {
            URI parsed = URI.create(url.trim());
            String host = parsed.getHost() == null ? "" : parsed.getHost().toLowerCase();
            if (!host.contains("youtube.com") && !host.contains("youtu.be")) {
                return ResponseEntity.ok(Map.of("title", fallback));
            }
            String oembedUrl = "https://www.youtube.com/oembed?url="
                    + URLEncoder.encode(url.trim(), StandardCharsets.UTF_8) + "&format=json";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(oembedUrl))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                JsonObject obj = JsonParser.parseString(resp.body()).getAsJsonObject();
                if (obj.has("title") && !obj.get("title").isJsonNull()) {
                    return ResponseEntity.ok(Map.of("title", obj.get("title").getAsString()));
                }
            }
        } catch (Exception ignored) {
        }
        return ResponseEntity.ok(Map.of("title", fallback));
    }

    @GetMapping("/proxy")
    public ResponseEntity<StreamingResponseBody> proxyStream(
            @RequestParam String url,
            @RequestHeader(value = "Range", required = false) String rangeHeader) {
        URI targetUri;
        try {
            targetUri = URI.create(url.trim());
        } catch (Exception e) {
            return ResponseEntity.badRequest().build();
        }

        if (!isAllowedProxyHost(targetUri)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        try {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(targetUri)
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "AniSync-Proxy/1.0")
                    .GET();
            if (rangeHeader != null && !rangeHeader.isBlank()) {
                reqBuilder.header("Range", rangeHeader);
            }

            HttpResponse<InputStream> resp = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
            int status = resp.statusCode();
            if (status >= 400) {
                try (InputStream errIn = resp.body()) {
                    // close upstream stream
                }
                return ResponseEntity.status(status).build();
            }

            String contentType = resp.headers().firstValue("content-type").orElse("application/octet-stream");
            boolean isM3u8 = targetUri.toString().toLowerCase().contains(".m3u8")
                    || contentType.toLowerCase().contains("mpegurl");

            if (isM3u8) {
                byte[] rawBytes;
                try (InputStream in = resp.body()) {
                    rawBytes = in.readAllBytes();
                }
                String playlist = new String(rawBytes, StandardCharsets.UTF_8);
                String rewritten = rewriteM3u8(playlist, resp.uri());
                byte[] outBytes = rewritten.getBytes(StandardCharsets.UTF_8);

                StreamingResponseBody body = out -> out.write(outBytes);
                return ResponseEntity.ok()
                        .header(HttpHeaders.CACHE_CONTROL, "no-store")
                        .contentType(MediaType.parseMediaType("application/vnd.apple.mpegurl;charset=UTF-8"))
                        .body(body);
            }

            HttpHeaders headers = new HttpHeaders();
            headers.set(HttpHeaders.CONTENT_TYPE, contentType);
            resp.headers().firstValue("content-length").ifPresent(v -> headers.set(HttpHeaders.CONTENT_LENGTH, v));
            resp.headers().firstValue("content-range").ifPresent(v -> headers.set(HttpHeaders.CONTENT_RANGE, v));
            resp.headers().firstValue("accept-ranges").ifPresent(v -> headers.set(HttpHeaders.ACCEPT_RANGES, v));

            InputStream upstream = resp.body();
            StreamingResponseBody body = out -> {
                try (InputStream in = upstream) {
                    byte[] buf = new byte[8192];
                    int len;
                    while ((len = in.read(buf)) != -1) {
                        out.write(buf, 0, len);
                    }
                }
            };

            return ResponseEntity.status(status).headers(headers).body(body);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
        }
    }

    private boolean isAllowedProxyHost(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (!"https".equals(scheme) && !"http".equals(scheme)) return false;
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
        return host.equals("test-streams.mux.dev")
                || host.endsWith(".mux.dev")
                || host.equals("demo.unified-streaming.com")
                || host.endsWith(".unified-streaming.com")
                || host.equals("archive.org")
                || host.endsWith(".archive.org");
    }

    private String rewriteM3u8(String playlist, URI baseUri) {
        String[] lines = playlist.split("\\r?\\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                sb.append(line);
            } else if (trimmed.startsWith("#")) {
                Matcher m = M3U8_URI_ATTR.matcher(line);
                StringBuffer replaced = new StringBuffer();
                while (m.find()) {
                    String resolved = baseUri.resolve(m.group(1)).toString();
                    String proxied = "/api/videos/proxy?url=" + URLEncoder.encode(resolved, StandardCharsets.UTF_8);
                    m.appendReplacement(replaced, Matcher.quoteReplacement("URI=\"" + proxied + "\""));
                }
                m.appendTail(replaced);
                sb.append(replaced);
            } else {
                String resolved = baseUri.resolve(trimmed).toString();
                String proxied = "/api/videos/proxy?url=" + URLEncoder.encode(resolved, StandardCharsets.UTF_8);
                sb.append(proxied);
            }
            if (i < lines.length - 1) sb.append('\n');
        }
        return sb.toString();
    }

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

            HttpRequest probeReq = HttpRequest.newBuilder()
                    .uri(URI.create(directUrl))
                    .timeout(Duration.ofSeconds(3))
                    .header("Range", "bytes=0-0")
                    .GET()
                    .build();
            HttpResponse<Void> probeResp = httpClient.send(probeReq, HttpResponse.BodyHandlers.discarding());
            if (probeResp.statusCode() != 200 && probeResp.statusCode() != 206) {
                return null;
            }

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
