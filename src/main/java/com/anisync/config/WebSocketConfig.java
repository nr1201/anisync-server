package com.anisync.config;

import com.anisync.handler.AnimeRoomHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final AnimeRoomHandler animeRoomHandler;

    public WebSocketConfig(AnimeRoomHandler animeRoomHandler) {
        this.animeRoomHandler = animeRoomHandler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // 將協定適配至指定路由，並開放跨來源存取
        registry.addHandler(animeRoomHandler, "/ws/room").setAllowedOrigins("*");
    }
}
