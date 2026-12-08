package com.example.anisync_server.handler;

import com.example.anisync_server.manager.RoomManager;
import com.example.anisync_server.model.AvatarState;
import com.example.anisync_server.service.CinemaAvatarService;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Component
public class AnimeRoomHandler extends TextWebSocketHandler {

    private final RoomManager roomManager;
    private final CinemaAvatarService avatarService;
    private final Gson gson = new Gson();
    private final ScheduledExecutorService heartbeatScheduler;

    public AnimeRoomHandler(RoomManager roomManager, CinemaAvatarService avatarService) {
        this.roomManager = roomManager;
        this.avatarService = avatarService;

        this.heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ws-heartbeat-reaper");
            t.setDaemon(true);
            return t;
        });
        // 每 10 秒檢查一次超過 35 秒沒心跳的連線（手機殺掉 App 或斷網）
        this.heartbeatScheduler.scheduleAtFixedRate(this::cleanupExpiredSessions, 10, 10, TimeUnit.SECONDS);
    }

    private void cleanupExpiredSessions() {
        try {
            List<WebSocketSession> expired = roomManager.getExpiredSessions(35_000L);
            for (WebSocketSession s : expired) {
                handleLeave(s);
                try {
                    if (s.isOpen()) {
                        s.close(CloseStatus.SESSION_NOT_RELIABLE);
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        try {
            roomManager.touchSession(session);

            JsonObject json = JsonParser.parseString(message.getPayload()).getAsJsonObject();
            String action = json.has("action") ? json.get("action").getAsString() : "";

            if ("PING".equals(action)) {
                return;
            }
            if ("LEAVE".equals(action)) {
                handleLeave(session);
                return;
            }

            String roomId = json.get("roomId").getAsString();

            if ("JOIN".equals(action)) {
                String user = json.get("user").getAsString();
                String color = json.has("color") ? json.get("color").getAsString() : "#4ecdc4";

                // 註冊使用者並取得被踢掉的同名舊 Session，順便把舊 3D 人物清掉
                List<String> kickedIds = roomManager.registerUser(roomId, user, session);
                for (String oldId : kickedIds) {
                    AvatarState kickedAvatar = avatarService.leaveRoom(roomId, oldId);
                    if (kickedAvatar != null) {
                        JsonObject leaveOldMsg = new JsonObject();
                        leaveOldMsg.addProperty("type", "AVATAR_LEAVE");
                        leaveOldMsg.addProperty("sessionId", oldId);
                        leaveOldMsg.addProperty("nickname", kickedAvatar.getNickname());
                        roomManager.broadcastToRoom(roomId, leaveOldMsg.toString());
                    }
                }

                // 1. 先取得房間內「原本就已經在的 3D 人物」並傳給剛進來的人
                Collection<AvatarState> existingAvatars = avatarService.getRoomAvatars(roomId);
                JsonObject initAvatarsMsg = new JsonObject();
                initAvatarsMsg.addProperty("type", "ROOM_AVATARS");
                initAvatarsMsg.addProperty("mySessionId", session.getId());
                initAvatarsMsg.add("avatars", gson.toJsonTree(existingAvatars));
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(initAvatarsMsg.toString()));
                }

                // 2. 幫剛進來的人分配 3D 座位，並廣播「新人物進場」給全房間（含自己）
                AvatarState myAvatar = avatarService.joinRoom(roomId, session.getId(), user, color);
                JsonObject joinAvatarMsg = new JsonObject();
                joinAvatarMsg.addProperty("type", "AVATAR_JOIN");
                joinAvatarMsg.add("avatar", gson.toJsonTree(myAvatar));
                roomManager.broadcastToRoom(roomId, joinAvatarMsg.toString());

                // 3. 保留原本的系統通知與在線名單廣播
                JsonObject res = new JsonObject();
                res.addProperty("type", "SYSTEM");
                res.addProperty("sender", "系統");
                res.addProperty("content", user + " 加入了放映室！");
                roomManager.broadcastToRoom(roomId, res.toString());

                broadcastUserList(roomId);

            } else if ("CHAT".equals(action)) {
                String user = json.get("user").getAsString();
                String content = json.get("content").getAsString();
                JsonObject res = new JsonObject();
                res.addProperty("type", "CHAT");
                res.addProperty("sender", user);
                res.addProperty("content", content);
                roomManager.broadcastToRoom(roomId, res.toString());

            } else if ("AVATAR_ACTION".equals(action)) {
                String avatarAction = json.has("avatarAction") ? json.get("avatarAction").getAsString() : "WAVE";
                AvatarState updated = avatarService.updateAction(roomId, session.getId(), avatarAction);
                if (updated != null) {
                    JsonObject res = new JsonObject();
                    res.addProperty("type", "AVATAR_ACTION");
                    res.addProperty("sessionId", session.getId());
                    res.addProperty("avatarAction", avatarAction);
                    roomManager.broadcastToRoom(roomId, res.toString());
                }

            } else if ("VIDEO_SYNC".equals(action)) {
                String syncAction = json.get("syncAction").getAsString();
                double time = json.has("time") ? json.get("time").getAsDouble() : 0.0;
                JsonObject res = new JsonObject();
                res.addProperty("type", "VIDEO_SYNC");
                res.addProperty("senderId", session.getId());
                res.addProperty("syncAction", syncAction);
                res.addProperty("time", time);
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
        statusMsg.add("users", gson.toJsonTree(userList));

        roomManager.broadcastToRoom(roomId, statusMsg.toString());
    }

    private void handleLeave(WebSocketSession session) {
        String roomId = roomManager.unregisterSession(session);
        if (roomId != null) {
            AvatarState removed = avatarService.leaveRoom(roomId, session.getId());
            String nickname = (removed != null)
                    ? removed.getNickname()
                    : (String) session.getAttributes().get("userName");

            if (removed != null) {
                JsonObject leaveMsg = new JsonObject();
                leaveMsg.addProperty("type", "AVATAR_LEAVE");
                leaveMsg.addProperty("sessionId", session.getId());
                leaveMsg.addProperty("nickname", removed.getNickname());
                roomManager.broadcastToRoom(roomId, leaveMsg.toString());
            }

            if (nickname != null && !nickname.isEmpty()) {
                JsonObject sysMsg = new JsonObject();
                sysMsg.addProperty("type", "SYSTEM");
                sysMsg.addProperty("sender", "系統");
                sysMsg.addProperty("content", nickname + " 離開了放映室！");
                roomManager.broadcastToRoom(roomId, sysMsg.toString());
            }

            broadcastUserList(roomId);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        handleLeave(session);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        handleLeave(session);
    }
}
