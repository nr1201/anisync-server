package com.example.anisync_server.manager;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RoomManager {

    public enum JoinResult {
        SUCCESS,
        DUPLICATE_USERNAME,
        ROOM_FULL
    }

    // 房間連線管理：RoomId -> Set<WebSocketSession>
    private final Map<String, Set<WebSocketSession>> roomSessions = new ConcurrentHashMap<>();

    // 使用者名稱對照：RoomId -> Map<SessionId, UserName>
    private final Map<String, Map<String, String>> roomUsers = new ConcurrentHashMap<>();

    // 嘗試加入房間：檢查斷線殘留、暱稱重複與人數上限
    public synchronized JoinResult tryRegisterUser(String roomId, String username, WebSocketSession session, int maxCapacity) {
        Set<WebSocketSession> sessions = roomSessions.computeIfAbsent(roomId, k -> ConcurrentHashMap.newKeySet());
        Map<String, String> users = roomUsers.computeIfAbsent(roomId, k -> new ConcurrentHashMap<>());

        // 1. 先清理已關閉的殘留連線，避免佔用名額
        Iterator<Map.Entry<String, String>> it = users.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> entry = it.next();
            String existingId = entry.getKey();
            WebSocketSession existingSession = null;
            for (WebSocketSession s : sessions) {
                if (s.getId().equals(existingId)) {
                    existingSession = s;
                    break;
                }
            }
            if (existingSession == null || !existingSession.isOpen()) {
                it.remove();
                if (existingSession != null) {
                    sessions.remove(existingSession);
                }
            } else if (entry.getValue().equals(username)) {
                return JoinResult.DUPLICATE_USERNAME;
            }
        }

        // 2. 檢查是否已達該房間座位數上限
        if (users.size() >= maxCapacity) {
            return JoinResult.ROOM_FULL;
        }

        // 3. 保存新 Session 與 User
        sessions.add(session);
        users.put(session.getId(), username);

        session.getAttributes().put("roomId", roomId);
        session.getAttributes().put("userName", username);

        System.out.printf("[Java Concurrency] 使用者 [%s] 加入房間 [%s] (%d/%d)%n", username, roomId, users.size(), maxCapacity);
        return JoinResult.SUCCESS;
    }

    public int getOnlineCount(String roomId) {
        Map<String, String> users = roomUsers.get(roomId);
        return (users != null) ? users.size() : 0;
    }

    public List<String> getUserList(String roomId) {
        Map<String, String> users = roomUsers.get(roomId);
        if (users != null) {
            return new ArrayList<>(users.values());
        }
        return Collections.emptyList();
    }

    public String unregisterSession(WebSocketSession session) {
        String roomId = (String) session.getAttributes().get("roomId");
        String username = (String) session.getAttributes().get("userName");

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

    public void broadcastToRoom(String roomId, String payload) {
        Set<WebSocketSession> sessions = roomSessions.get(roomId);
        if (sessions != null) {
            TextMessage msg = new TextMessage(payload);
            for (WebSocketSession s : sessions) {
                if (s.isOpen()) {
                    try {
                        s.sendMessage(msg);
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                }
            }
        }
    }
}
