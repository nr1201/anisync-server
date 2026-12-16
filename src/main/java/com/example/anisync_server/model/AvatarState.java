package com.example.anisync_server.model;

public class AvatarState {
    private String sessionId;
    private String roomId;
    private String nickname;
    private String color;
    private String pantsStyle;
    private String pantsColor;
    private String hairStyle;
    private String hairColor;
    private int seatIndex;
    private String seatNumber;
    private double x;
    private double y;
    private double z;
    private String action;

    public AvatarState() {}

    public AvatarState(String sessionId, String roomId, String nickname, String color,
                       int seatIndex, String seatNumber, double x, double y, double z) {
        this(sessionId, roomId, nickname, color, "long", "#334155", "short", "#1e1b18",
             seatIndex, seatNumber, x, y, z);
    }

    public AvatarState(String sessionId, String roomId, String nickname, String color,
                       String pantsStyle, String pantsColor, String hairStyle, String hairColor,
                       int seatIndex, String seatNumber, double x, double y, double z) {
        this.sessionId = sessionId;
        this.roomId = roomId;
        this.nickname = nickname;
        this.color = color;
        this.pantsStyle = pantsStyle;
        this.pantsColor = pantsColor;
        this.hairStyle = hairStyle;
        this.hairColor = hairColor;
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

    public String getPantsStyle() { return pantsStyle; }
    public void setPantsStyle(String pantsStyle) { this.pantsStyle = pantsStyle; }

    public String getPantsColor() { return pantsColor; }
    public void setPantsColor(String pantsColor) { this.pantsColor = pantsColor; }

    public String getHairStyle() { return hairStyle; }
    public void setHairStyle(String hairStyle) { this.hairStyle = hairStyle; }

    public String getHairColor() { return hairColor; }
    public void setHairColor(String hairColor) { this.hairColor = hairColor; }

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
