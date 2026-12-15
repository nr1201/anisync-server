package com.example.anisync_server.service;

import com.example.anisync_server.model.AvatarState;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class CinemaAvatarService {

    private final Map<String, Map<String, AvatarState>> roomAvatars = new ConcurrentHashMap<>();
    public static final int ROWS = 3;
    public static final int COLS = 5;
    public static final int MAX_SEATS = ROWS * COLS;

    public synchronized AvatarState joinRoom(String roomId, String sessionId, String nickname, String color) {
        Map<String, AvatarState> avatars = roomAvatars.computeIfAbsent(roomId, k -> new ConcurrentHashMap<>());

        Set<Integer> occupiedSeats = new HashSet<>();
        for (AvatarState existing : avatars.values()) {
            occupiedSeats.add(existing.getSeatIndex());
        }

        int seatIndex = 0;
        while (seatIndex < MAX_SEATS && occupiedSeats.contains(seatIndex)) {
            seatIndex++;
        }
        if (seatIndex >= MAX_SEATS) {
            return null;
        }

        int row = seatIndex / COLS;
        int col = seatIndex % COLS;
        String seatNumber = String.valueOf((char) ('A' + row)) + (col + 1);
        double x = (col - 2) * 2.2;
        double y = 0.0;
        double z = 1.5 + row * 2.6;

        String safeColor = (color != null && !color.trim().isEmpty()) ? color : "#4ecdc4";
        AvatarState avatar = new AvatarState(sessionId, roomId, nickname, safeColor, seatIndex, seatNumber, x, y, z);
        avatars.put(sessionId, avatar);
        return avatar;
    }

    public Collection<AvatarState> getRoomAvatars(String roomId) {
        Map<String, AvatarState> avatars = roomAvatars.get(roomId);
        return avatars != null ? new ArrayList<>(avatars.values()) : Collections.emptyList();
    }

    public AvatarState updateAction(String roomId, String sessionId, String action) {
        Map<String, AvatarState> avatars = roomAvatars.get(roomId);
        if (avatars != null && avatars.containsKey(sessionId)) {
            AvatarState avatar = avatars.get(sessionId);
            avatar.setAction(action);
            return avatar;
        }
        return null;
    }

    public AvatarState leaveRoom(String roomId, String sessionId) {
        Map<String, AvatarState> avatars = roomAvatars.get(roomId);
        if (avatars != null) {
            AvatarState removed = avatars.remove(sessionId);
            if (avatars.isEmpty()) {
                roomAvatars.remove(roomId);
            }
            return removed;
        }
        return null;
    }
}
