package com.example.anisync_server.handler;

import com.example.anisync_server.manager.RoomManager;
import com.example.anisync_server.model.AvatarState;
import com.example.anisync_server.service.CinemaAvatarService;
import com.example.anisync_server.service.DiscordWebhookService;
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
    private final DiscordWebhookService discordWebhookService;
    private final Gson gson = new Gson();

    public AnimeRoomHandler(RoomManager roomManager,
                            CinemaAvatarService avatarService,
                            DiscordWebhookService discordWebhookService) {
        this.roomManager = roomManager;
        this.avatarService = avatarService;
        this.discordWebhookService = discordWebhookService;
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
                String pantsStyle = json.has("pantsStyle") ? json.get("pantsStyle").getAsString() : "long";
                String pantsColor = json.has("pantsColor") ? json.get("pantsColor").getAsString() : "#334155";
                String hairStyle = json.has("hairStyle") ? json.get("hairStyle").getAsString() : "short";
                String hairColor = json.has("hairColor") ? json.get("hairColor").getAsString() : "#1e1b18";
                Integer preferredSeatIndex = (json.has("seatIndex") && !json.get("seatIndex").isJsonNull())
                        ? json.get("seatIndex").getAsInt()
                        : null;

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

                Collection<AvatarState> existingAvatars = avatarService.getRoomAvatars(roomId);

                CinemaAvatarService.SeatJoinResult seatResult =
                        avatarService.joinRoomWithSeat(
                                roomId, session.getId(), user, color,
                                pantsStyle, pantsColor, hairStyle, hairColor, preferredSeatIndex
                        );

                if (seatResult.getStatus() != CinemaAvatarService.SeatJoinResult.Status.SUCCESS) {
                    roomManager.unregisterSession(session);
                    if (seatResult.getStatus() == CinemaAvatarService.SeatJoinResult.Status.SEAT_OCCUPIED && preferredSeatIndex != null) {
                        String seatLabel = CinemaAvatarService.formatSeatNumber(preferredSeatIndex);
                        sendJoinErrorAndClose(session, "座位 " + seatLabel + " 剛剛被其他觀眾選走了，請改選其他座位！");
                    } else if (seatResult.getStatus() == CinemaAvatarService.SeatJoinResult.Status.INVALID_SEAT) {
                        sendJoinErrorAndClose(session, "無效的座位編號，請重新選擇座位！");
                    } else {
                        sendJoinErrorAndClose(session, "放映室 " + roomId + " 已滿座（上限 " + CinemaAvatarService.MAX_SEATS + " 人），請選擇其他放映室！");
                    }
                    return;
                }

                AvatarState myAvatar = seatResult.getAvatar();
                RoomManager.RoomVideoState currentVideo = roomManager.getRoomVideo(roomId);

                JsonObject videoInfo = new JsonObject();
                videoInfo.addProperty("url", currentVideo.getUrl());
                videoInfo.addProperty("title", currentVideo.getTitle());

                JsonObject initAvatarsMsg = new JsonObject();
                initAvatarsMsg.addProperty("type", "ROOM_AVATARS");
                initAvatarsMsg.addProperty("mySessionId", session.getId());
                initAvatarsMsg.add("avatars", gson.toJsonTree(existingAvatars));
                initAvatarsMsg.add("currentVideo", videoInfo);
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(initAvatarsMsg.toString()));
                }

                JsonObject joinAvatarMsg = new JsonObject();
                joinAvatarMsg.addProperty("type", "AVATAR_JOIN");
                joinAvatarMsg.add("avatar", gson.toJsonTree(myAvatar));
                roomManager.broadcastToRoom(roomId, joinAvatarMsg.toString());

                JsonObject res = new JsonObject();
                res.addProperty("type", "SYSTEM");
                res.addProperty("sender", "系統");
                res.addProperty("content", user + " 加入了放映室！（座位 " + myAvatar.getSeatNumber() + "）");
                roomManager.broadcastToRoom(roomId, res.toString());

                broadcastUserList(roomId);

                // 已關閉進房自動通知，改由使用者點擊「📣 揪團」主動推播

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

            } else if ("VIDEO_CHANGE".equals(action)) {
                String videoUrl = json.has("videoUrl") ? json.get("videoUrl").getAsString().trim() : "";
                String videoTitle = json.has("videoTitle") ? json.get("videoTitle").getAsString().trim() : "自訂影片";
                if (videoUrl.startsWith("/videos/") || videoUrl.startsWith("http://") || videoUrl.startsWith("https://")) {
                    roomManager.setRoomVideo(roomId, videoUrl, videoTitle);

                    JsonObject res = new JsonObject();
                    res.addProperty("type", "VIDEO_CHANGE");
                    res.addProperty("senderId", session.getId());
                    res.addProperty("videoUrl", videoUrl);
                    res.addProperty("videoTitle", videoTitle);
                    roomManager.broadcastToRoom(roomId, res.toString());

                    String user = (String) session.getAttributes().getOrDefault("userName", "觀眾");
                    JsonObject sysMsg = new JsonObject();
                    sysMsg.addProperty("type", "SYSTEM");
                    sysMsg.addProperty("sender", "系統");
                    sysMsg.addProperty("content", "🎬 " + user + " 已將放映影片切換為：" + videoTitle);
                    roomManager.broadcastToRoom(roomId, sysMsg.toString());
                }

            } else if ("DISCORD_INVITE".equals(action)) {
                String user = (String) session.getAttributes().getOrDefault("userName", "同好");
                RoomManager.RoomVideoState currentVideo = roomManager.getRoomVideo(roomId);
                boolean sent = discordWebhookService.notifyRoomOpened(roomId, user, currentVideo.getTitle(), false);

                JsonObject sysMsg = new JsonObject();
                sysMsg.addProperty("type", "SYSTEM");
                sysMsg.addProperty("sender", "系統");
                sysMsg.addProperty("content", sent
                        ? "📣 " + user + " 已發送揪團通知到 Discord 頻道！"
                        : "⏳ 剛剛才通知過 Discord，請過 30 秒後再試一次。");
                roomManager.broadcastToRoom(roomId, sysMsg.toString());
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
