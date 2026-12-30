package com.example.anisync_server.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/config")
public class DiscordConfigController {

    @Value("${discord.client-id:}")
    private String clientId;

    @GetMapping("/discord")
    public ResponseEntity<Map<String, Object>> getDiscordConfig() {
        String trimmed = clientId == null ? "" : clientId.trim();
        boolean enabled = !trimmed.isEmpty();
        return ResponseEntity.ok(Map.of(
                "clientId", trimmed,
                "enabled", enabled
        ));
    }
}
