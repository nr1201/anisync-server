package com.example.anisync_server.controller;

import com.example.anisync_server.model.AvatarState;
import com.example.anisync_server.service.CinemaAvatarService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

@RestController
@RequestMapping("/api/rooms")
public class CinemaRoomController {

    private final CinemaAvatarService avatarService;

    public CinemaRoomController(CinemaAvatarService avatarService) {
        this.avatarService = avatarService;
    }

    @GetMapping("/{roomId}/seats")
    public Map<String, Object> getRoomSeats(@PathVariable String roomId) {
        Collection<AvatarState> avatars = avatarService.getRoomAvatars(roomId);
        List<Map<String, Object>> occupiedSeats = new ArrayList<>();

        for (AvatarState avatar : avatars) {
            Map<String, Object> seatInfo = new LinkedHashMap<>();
            seatInfo.put("seatIndex", avatar.getSeatIndex());
            seatInfo.put("seatNumber", avatar.getSeatNumber());
            seatInfo.put("nickname", avatar.getNickname());
            seatInfo.put("color", avatar.getColor());
            occupiedSeats.add(seatInfo);
        }

        occupiedSeats.sort(Comparator.comparingInt(s -> (Integer) s.get("seatIndex")));

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("roomId", roomId);
        response.put("rows", CinemaAvatarService.ROWS);
        response.put("cols", CinemaAvatarService.COLS);
        response.put("maxSeats", CinemaAvatarService.MAX_SEATS);
        response.put("occupiedSeats", occupiedSeats);
        return response;
    }
}
