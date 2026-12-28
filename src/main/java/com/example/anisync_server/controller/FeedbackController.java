package com.example.anisync_server.controller;

import com.example.anisync_server.service.DiscordWebhookService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/feedback")
public class FeedbackController {

    private final DiscordWebhookService discordWebhookService;

    public FeedbackController(DiscordWebhookService discordWebhookService) {
        this.discordWebhookService = discordWebhookService;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> submitFeedback(@RequestBody Map<String, Object> body) {
        String roomId = String.valueOf(body.getOrDefault("roomId", "-"));
        String nickname = String.valueOf(body.getOrDefault("nickname", "匿名觀眾")).trim();
        if (nickname.isEmpty()) nickname = "匿名觀眾";

        int rating = 5;
        try {
            rating = Integer.parseInt(String.valueOf(body.getOrDefault("rating", 5)));
            rating = Math.max(1, Math.min(5, rating));
        } catch (NumberFormatException ignored) {
        }

        String highlights = String.valueOf(body.getOrDefault("highlights", "未填寫"));
        String wishMovie = String.valueOf(body.getOrDefault("wishMovie", "無"));

        discordWebhookService.sendFeedbackEmbed(roomId, nickname, rating, highlights, wishMovie);
        return ResponseEntity.ok(Map.of("status", "ok", "message", "感謝回饋！已同步推播至 Discord 頻道。"));
    }
}
