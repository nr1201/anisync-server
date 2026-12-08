package com.example.anisync_server.manager;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RoomManager {
    // 房間連線管理：RoomId -> Set<WebSocketSession>
    private final Map<String, Set<WebSocketSession>> roomSessions = new ConcurrentHashMap<>();

    // 使用者名稱對照：RoomId -> Map<SessionId, UserName>
    private final Map<String, Map<String, String>> roomUsers = new ConcurrentHashMap<>();

    // 記錄每個 Session 最後活動時間（毫秒）
    private final Map<String, Long> sessionLastActive = new ConcurrentHashMap<>();

    // 加入房間（回傳被踢除的重複舊 Session ID 列表）
    public List<String> registerUser(String roomId, String username, WebSocketSession session) {
        Set<WebSocketSession> sessions = roomSessions.computeIfAbsent(roomId, k -> ConcurrentHashMap.newKeySet());
        Map<String, String> users = roomUsers.computeIfAbsent(roomId, k -> new ConcurrentHashMap<>());

        // 防幽靈機制：如果房間裡已經有同名使用者，強制踢除並關閉舊連線
        List<String> oldSessionIds = new ArrayList<>();
        for (Map.Entry<String, String> entry : users.entrySet()) {
            if (entry.getValue().equals(username) && !entry.getKey().equals(session.getId())) {
                oldSessionIds.add(entry.getKey());
            }
        }

        for (String oldId : oldSessionIds) {
            users.remove(oldId);
            sessionLastActive.remove(oldId);
            for (WebSocketSession s : sessions) {
                if (s.getId().equals(oldId)) {
                    sessions.remove(s);
                    synchronized (s) {
                        s.getAttributes().remove("roomId");
                    }
                    try {
                        if (s.isOpen()) {
                            s.close();
                        }
                    } catch (IOException ignored) {}
                    System.out.printf("[Java Concurrency] 自動踢除重複幽靈連線: [%s] (舊Session: %s)%n", username, oldId);
                    break;
                }
            }
        }

        // 保存新 Session 與 User
        sessions.add(session);
        users.put(session.getId(), username);
        sessionLastActive.put(session.getId(), System.currentTimeMillis());

        // 綁定屬性到 Session，斷線時好查詢
        session.getAttributes().put("roomId", roomId);
        session.getAttributes().put("userName", username);

        System.out.printf("[Java Concurrency] 使用者 [%s] 加入房間 [%s]%n", username, roomId);
        return oldSessionIds;
    }

    // 更新心跳時間
    public void touchSession(WebSocketSession session) {
        sessionLastActive.put(session.getId(), System.currentTimeMillis());
    }

    // 找出已斷線或超過 timeoutMillis 沒回應的 Session
    public List<WebSocketSession> getExpiredSessions(long timeoutMillis) {
        long now = System.currentTimeMillis();
        List<WebSocketSession> expired = new ArrayList<>();
        for (Set<WebSocketSession> sessions : roomSessions.values()) {
            for (WebSocketSession s : sessions) {
                long lastActive = sessionLastActive.getOrDefault(s.getId(), now);
                if (!s.isOpen() || (now - lastActive > timeoutMillis)) {
                    expired.add(s);
                }
            }
        }
        return expired;
    }

    // 取得指定房間在線人數
    public int getOnlineCount(String roomId) {
        Map<String, String> users = roomUsers.get(roomId);
        return (users != null) ? users.size() : 0;
    }

    // 取得指定房間所有在線使用者名單 (List)
    public List<String> getUserList(String roomId) {
        Map<String, String> users = roomUsers.get(roomId);
        if (users != null) {
            return new ArrayList<>(users.values());
        }
        return Collections.emptyList();
    }

    // 使用者退出（保證同一 Session 只會回傳一次 roomId，避免重複廣播離開）
    public String unregisterSession(WebSocketSession session) {
        String roomId;
        String username;
        synchronized (session) {
            roomId = (String) session.getAttributes().remove("roomId");
            username = (String) session.getAttributes().get("userName");
        }
        sessionLastActive.remove(session.getId());

        if (roomId != null) {
            Set<WebSocketSession> sessions = roomSessions.get(roomId);
            if (sessions != null) {
                sessions.remove(session);
                if (sessions.isEmpty()) {
                    roomSessions.remove(roomId);
                }
            }

            Map<String, String> users = roomUsers.get(roomId);
            if (users != null) {
                users.remove(session.getId());
                if (users.isEmpty()) {
                    roomUsers.remove(roomId);
                }
            }
            System.out.printf("[Java Concurrency] 使用者 [%s] 離開房間 [%s]%n", username, roomId);
        }
        return roomId;
    }

    // 廣播給房間所有人
    public void broadcastToRoom(String roomId, String payload) {
        Set<WebSocketSession> sessions = roomSessions.get(roomId);
        if (sessions != null) {
            TextMessage msg = new TextMessage(payload);
            for (WebSocketSession s : sessions) {
                if (s.isOpen()) {
                    try {
                        s.sendMessage(msg);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            }
        }
    }
}
