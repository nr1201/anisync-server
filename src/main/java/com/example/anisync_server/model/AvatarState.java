package com.example.anisync_server.model;

public class AvatarState {
    private String sessionId;
    private String roomId;
    private String nickname;
    private String color;
    private int seatIndex;
    private String seatNumber;
    private double x;
    private double y;
    private double z;
    private String action;

    public AvatarState() {}

    public AvatarState(String sessionId, String roomId, String nickname, String color,
                       int seatIndex, String seatNumber, double x, double y, double z) {
        this.sessionId = sessionId;
        this.roomId = roomId;
        this.nickname = nickname;
        this.color = color;
        this.seatIndex = seatIndex;
        this.seatNumber = seatNumber;
        this.x = x;
        this.y = y;
        this.z = z;
        this.action = "SIT";
    }

    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }

    public String getRoomId() { return roomId; }
    public void setRoomId(String roomId) { this.roomId = roomId; }

    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }

    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }

    public int getSeatIndex() { return seatIndex; }
    public void setSeatIndex(int seatIndex) { this.seatIndex = seatIndex; }

    public String getSeatNumber() { return seatNumber; }
    public void setSeatNumber(String seatNumber) { this.seatNumber = seatNumber; }

    public double getX() { return x; }
    public void setX(double x) { this.x = x; }

    public double getY() { return y; }
    public void setY(double y) { this.y = y; }

    public double getZ() { return z; }
    public void setZ(double z) { this.z = z; }

    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
}
