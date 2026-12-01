package com.anisync.handler;

import com.anisync.manager.RoomManager;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * 處理 WebSocket 傳輸層事件的 Handler
 */
@Component
public class AnimeRoomHandler extends TextWebSocketHandler {

    private final RoomManager roomManager;

    // 依賴注入 (DI)
    public AnimeRoomHandler(RoomManager roomManager) {
        this.roomManager = roomManager;
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        JsonObject json = JsonParser.parseString(payload).getAsJsonObject();

        String action = json.get("action").getAsString();
        String roomId = json.get("roomId").getAsString();

        switch (action) {
            case "JOIN":
                roomManager.registerSession(roomId, session);
                sendSystemNotice(roomId, "新同好加入了放映室！");
                break;
            case "CHAT":
                String user = json.get("user").getAsString();
                String content = json.get("content").getAsString();
                dispatchChatMessage(roomId, user, content);
                break;
            default:
                break;
        }
    }

    private void dispatchChatMessage(String roomId, String user, String content) {
        JsonObject response = new JsonObject();
        response.addProperty("type", "MESSAGE");
        response.addProperty("sender", user);
        response.addProperty("content", content);
        roomManager.broadcastToRoom(roomId, response.toString());
    }

    private void sendSystemNotice(String roomId, String notice) {
        JsonObject response = new JsonObject();
        response.addProperty("type", "SYSTEM");
        response.addProperty("sender", "系統通知");
        response.addProperty("content", notice);
        roomManager.broadcastToRoom(roomId, response.toString());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        roomManager.unregisterSession(session);
    }
}
