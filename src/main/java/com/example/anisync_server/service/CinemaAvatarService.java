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
    public static final double ROW_STEP_HEIGHT = 0.55;

    public static class SeatJoinResult {
        public enum Status {
            SUCCESS,
            ROOM_FULL,
            SEAT_OCCUPIED,
            INVALID_SEAT
        }

        private final Status status;
        private final AvatarState avatar;

        public SeatJoinResult(Status status, AvatarState avatar) {
            this.status = status;
            this.avatar = avatar;
        }

        public Status getStatus() { return status; }
        public AvatarState getAvatar() { return avatar; }
    }

    public static String formatSeatNumber(int seatIndex) {
        int row = seatIndex / COLS;
        int col = seatIndex % COLS;
        return String.valueOf((char) ('A' + row)) + (col + 1);
    }

    public synchronized AvatarState joinRoom(String roomId, String sessionId, String nickname, String color) {
        return joinRoomWithSeat(roomId, sessionId, nickname, color, null).getAvatar();
    }

    public synchronized SeatJoinResult joinRoomWithSeat(
            String roomId, String sessionId, String nickname, String color, Integer preferredSeatIndex) {
        return joinRoomWithSeat(roomId, sessionId, nickname, color,
                "long", "#334155", "short", "#1e1b18", preferredSeatIndex);
    }

    public synchronized SeatJoinResult joinRoomWithSeat(
            String roomId, String sessionId, String nickname, String color,
            String pantsStyle, String pantsColor, String hairStyle, String hairColor,
            Integer preferredSeatIndex) {
        Map<String, AvatarState> avatars = roomAvatars.computeIfAbsent(roomId, k -> new ConcurrentHashMap<>());

        Set<Integer> occupiedSeats = new HashSet<>();
        for (AvatarState existing : avatars.values()) {
            occupiedSeats.add(existing.getSeatIndex());
        }

        if (occupiedSeats.size() >= MAX_SEATS) {
            return new SeatJoinResult(SeatJoinResult.Status.ROOM_FULL, null);
        }

        int seatIndex;
        if (preferredSeatIndex != null) {
            if (preferredSeatIndex < 0 || preferredSeatIndex >= MAX_SEATS) {
                return new SeatJoinResult(SeatJoinResult.Status.INVALID_SEAT, null);
            }
            if (occupiedSeats.contains(preferredSeatIndex)) {
                return new SeatJoinResult(SeatJoinResult.Status.SEAT_OCCUPIED, null);
            }
            seatIndex = preferredSeatIndex;
        } else {
            seatIndex = 0;
            while (seatIndex < MAX_SEATS && occupiedSeats.contains(seatIndex)) {
                seatIndex++;
            }
            if (seatIndex >= MAX_SEATS) {
                return new SeatJoinResult(SeatJoinResult.Status.ROOM_FULL, null);
            }
        }

        int row = seatIndex / COLS;
        int col = seatIndex % COLS;
        String seatNumber = formatSeatNumber(seatIndex);
        double x = (col - 2) * 2.2;
        double y = row * ROW_STEP_HEIGHT;
        double z = 1.5 + row * 2.6;

        String safeColor = (color != null && !color.trim().isEmpty()) ? color : "#4ecdc4";
        String safePantsStyle = (pantsStyle != null && !pantsStyle.trim().isEmpty()) ? pantsStyle : "long";
        String safePantsColor = (pantsColor != null && !pantsColor.trim().isEmpty()) ? pantsColor : "#334155";
        String safeHairStyle = (hairStyle != null && !hairStyle.trim().isEmpty()) ? hairStyle : "short";
        String safeHairColor = (hairColor != null && !hairColor.trim().isEmpty()) ? hairColor : "#1e1b18";

        AvatarState avatar = new AvatarState(
                sessionId, roomId, nickname, safeColor,
                safePantsStyle, safePantsColor, safeHairStyle, safeHairColor,
                seatIndex, seatNumber, x, y, z
        );
        avatars.put(sessionId, avatar);
        return new SeatJoinResult(SeatJoinResult.Status.SUCCESS, avatar);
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
