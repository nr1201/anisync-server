package com.example.anisync_server.handler;

import com.example.anisync_server.manager.RoomManager;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.List;

@Component
public class AnimeRoomHandler extends TextWebSocketHandler {

    private final RoomManager roomManager;
    private final Gson gson = new Gson();

    public AnimeRoomHandler(RoomManager roomManager) {
        this.roomManager = roomManager;
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        try {
            JsonObject json = JsonParser.parseString(message.getPayload()).getAsJsonObject();
            String action = json.get("action").getAsString();
            String roomId = json.get("roomId").getAsString();

            if ("JOIN".equals(action)) {
                String user = json.get("user").getAsString();
                roomManager.registerUser(roomId, user, session);

                // 1. 廣播系統進入訊息
                JsonObject res = new JsonObject();
                res.addProperty("type", "SYSTEM");
                res.addProperty("sender", "系統");
                res.addProperty("content", user + " 加入了放映室！");
                roomManager.broadcastToRoom(roomId, res.toString());

                // 2. 廣播最新在線名單及人數
                broadcastUserList(roomId);

            } else if ("CHAT".equals(action)) {
                String user = json.get("user").getAsString();
                String content = json.get("content").getAsString();
                JsonObject res = new JsonObject();
                res.addProperty("type", "CHAT");
                res.addProperty("sender", user);
                res.addProperty("content", content);
                roomManager.broadcastToRoom(roomId, res.toString());
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void broadcastUserList(String roomId) {
        List<String> userList = roomManager.getUserList(roomId);

        JsonObject statusMsg = new JsonObject();
        statusMsg.addProperty("type", "PRESENCE");
        statusMsg.addProperty("onlineCount", userList.size());
        statusMsg.add("users", gson.toJsonTree(userList)); // 序列化為 JSON 陣列

        roomManager.broadcastToRoom(roomId, statusMsg.toString());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String roomId = roomManager.unregisterSession(session);
        if (roomId != null) {
            // 人員離開，即時廣播最新名單
            broadcastUserList(roomId);
        }
    }
}
