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

@Component
public class AnimeRoomHandler extends TextWebSocketHandler {

    private final RoomManager roomManager;
    private final CinemaAvatarService avatarService;
    private final Gson gson = new Gson();

    public AnimeRoomHandler(RoomManager roomManager, CinemaAvatarService avatarService) {
        this.roomManager = roomManager;
        this.avatarService = avatarService;
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        try {
            JsonObject json = JsonParser.parseString(message.getPayload()).getAsJsonObject();
            String action = json.get("action").getAsString();
            String roomId = json.get("roomId").getAsString();

            if ("JOIN".equals(action)) {
                String user = json.get("user").getAsString().trim();
                String color = json.has("color") ? json.get("color").getAsString() : "#4ecdc4";

                RoomManager.JoinResult result = roomManager.tryRegisterUser(
                        roomId, user, session, CinemaAvatarService.MAX_SEATS
                );

                if (result == RoomManager.JoinResult.DUPLICATE_USERNAME) {
                    sendJoinErrorAndClose(session, "已經使用過暱稱「" + user + "」，請更換其他暱稱！");
                    return;
                }
                if (result == RoomManager.JoinResult.ROOM_FULL) {
                    sendJoinErrorAndClose(session, "放映室 " + roomId + " 已滿座（上限 " + CinemaAvatarService.MAX_SEATS + " 人），請選擇其他放映室！");
                    return;
                }

                // 1. 先取得房間內「原本就已經在的 3D 人物」
                Collection<AvatarState> existingAvatars = avatarService.getRoomAvatars(roomId);

                // 2. 幫剛進來的人分配 3D 座位
                AvatarState myAvatar = avatarService.joinRoom(roomId, session.getId(), user, color);
                if (myAvatar == null) {
                    roomManager.unregisterSession(session);
                    sendJoinErrorAndClose(session, "放映室 " + roomId + " 已滿座（上限 " + CinemaAvatarService.MAX_SEATS + " 人），請選擇其他放映室！");
                    return;
                }

                // 3. 傳送現有座位人物給剛進來的人
                JsonObject initAvatarsMsg = new JsonObject();
                initAvatarsMsg.addProperty("type", "ROOM_AVATARS");
                initAvatarsMsg.addProperty("mySessionId", session.getId());
                initAvatarsMsg.add("avatars", gson.toJsonTree(existingAvatars));
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(initAvatarsMsg.toString()));
                }

                // 4. 廣播「新人物進場」給全房間（含自己）
                JsonObject joinAvatarMsg = new JsonObject();
                joinAvatarMsg.addProperty("type", "AVATAR_JOIN");
                joinAvatarMsg.add("avatar", gson.toJsonTree(myAvatar));
                roomManager.broadcastToRoom(roomId, joinAvatarMsg.toString());

                // 5. 系統通知與在線名單廣播
                JsonObject res = new JsonObject();
                res.addProperty("type", "SYSTEM");
                res.addProperty("sender", "系統");
                res.addProperty("content", user + " 加入了放映室！（座位 " + myAvatar.getSeatNumber() + "）");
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

    private void sendJoinErrorAndClose(WebSocketSession session, String errorMsg) throws Exception {
        JsonObject errMsg = new JsonObject();
        errMsg.addProperty("type", "JOIN_ERROR");
        errMsg.addProperty("message", errorMsg);
        if (session.isOpen()) {
            session.sendMessage(new TextMessage(errMsg.toString()));
            session.close(CloseStatus.POLICY_VIOLATION);
        }
    }

    private void broadcastUserList(String roomId) {
        List<String> userList = roomManager.getUserList(roomId);

        JsonObject statusMsg = new JsonObject();
        statusMsg.addProperty("type", "PRESENCE");
        statusMsg.addProperty("onlineCount", userList.size());
        statusMsg.addProperty("maxCapacity", CinemaAvatarService.MAX_SEATS);
        statusMsg.add("users", gson.toJsonTree(userList));

        roomManager.broadcastToRoom(roomId, statusMsg.toString());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String roomId = roomManager.unregisterSession(session);
        if (roomId != null) {
            AvatarState removed = avatarService.leaveRoom(roomId, session.getId());
            if (removed != null) {
                JsonObject leaveMsg = new JsonObject();
                leaveMsg.addProperty("type", "AVATAR_LEAVE");
                leaveMsg.addProperty("sessionId", session.getId());
                leaveMsg.addProperty("nickname", removed.getNickname());
                roomManager.broadcastToRoom(roomId, leaveMsg.toString());

                JsonObject sysMsg = new JsonObject();
                sysMsg.addProperty("type", "SYSTEM");
                sysMsg.addProperty("sender", "系統");
                sysMsg.addProperty("content", removed.getNickname() + " 離開了放映室！");
                roomManager.broadcastToRoom(roomId, sysMsg.toString());
            }
            broadcastUserList(roomId);
        }
    }
}
