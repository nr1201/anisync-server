package com.anisync.manager;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * 虛擬放映室狀態管理核心 (Singleton)
 * 負責維護伺服器端所有在線連線與房間的對應映射
 */
@Component
public class RoomManager {

    // 核心資料結構：使用線程安全映射，避免 Race Condition
    private final Map<String, Set<WebSocketSession>> roomIndex = new ConcurrentHashMap<>();

    public void registerSession(String roomId, WebSocketSession session) {
        // 利用 computeIfAbsent 保證原子性操作 (Atomic Operation)
        roomIndex.computeIfAbsent(roomId, key -> new CopyOnWriteArraySet<>()).add(session);
        System.out.printf("[Java Concurrency] Session ID: %s 加入 Room: %s%n", session.getId(), roomId);
    }

    public void unregisterSession(WebSocketSession session) {
        roomIndex.forEach((roomId, sessionSet) -> {
            if (sessionSet.remove(session)) {
                System.out.printf("[Java Concurrency] Session ID: %s 退出 Room: %s%n", session.getId(), roomId);
            }
            // 資源釋放：若房間已無任何 Session，自記憶體中移除
            if (sessionSet.isEmpty()) {
                roomIndex.remove(roomId);
                System.out.printf("[JVM GC Hint] Room: %s 無在線實例，已移除映射以釋放資源%n", roomId);
            }
        });
    }

    public void broadcastToRoom(String roomId, String payload) {
        Set<WebSocketSession> sessions = roomIndex.get(roomId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }

        TextMessage message = new TextMessage(payload);
        // CopyOnWriteArraySet 在此處 iterate 時具備 Snapshot 特性，免加鎖防併發衝突
        for (WebSocketSession session : sessions) {
            if (session.isOpen()) {
                try {
                    session.sendMessage(message);
                } catch (IOException e) {
                    System.err.printf("[Socket I/O Error] 發送至 %s 失敗: %s%n", session.getId(), e.getMessage());
                }
            }
        }
    }
}
