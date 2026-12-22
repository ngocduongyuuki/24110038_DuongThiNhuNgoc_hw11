package com.supportchat.model;

/**
 * DTO tóm tắt thông tin một phòng chat để:
 * 1. Trả về qua REST API GET /api/rooms khi nhân viên mở trang /support.
 * 2. Broadcast qua kênh /topic/support/notifications để cập nhật danh sách khách hàng real-time.
 */
public class RoomSummary {

    private String roomId;
    private String customerName;
    private boolean online;
    private String lastMessage;
    private String lastActivityTime;
    private long lastActivityEpoch;
    private int unreadCount;

    /** Loại sự kiện thông báo: NEW_ROOM, NEW_MESSAGE, USER_LEFT, ROOM_UPDATED */
    private String eventType;

    /** Tin nhắn mới nhất liên quan đến sự kiện (có thể null khi chỉ nạp danh sách ban đầu) */
    private ChatMessage latestMessage;

    public RoomSummary() {
    }

    public RoomSummary(String roomId, String customerName, boolean online,
                       String lastMessage, String lastActivityTime, long lastActivityEpoch,
                       int unreadCount, String eventType, ChatMessage latestMessage) {
        this.roomId = roomId;
        this.customerName = customerName;
        this.online = online;
        this.lastMessage = lastMessage;
        this.lastActivityTime = lastActivityTime;
        this.lastActivityEpoch = lastActivityEpoch;
        this.unreadCount = unreadCount;
        this.eventType = eventType;
        this.latestMessage = latestMessage;
    }

    public static RoomSummary fromRoom(ChatRoom room, String eventType, ChatMessage latestMessage) {
        return new RoomSummary(
                room.getRoomId(),
                room.getCustomerName(),
                room.isOnline(),
                room.getLastMessage(),
                room.getLastActivityTime(),
                room.getLastActivityEpoch(),
                room.getUnreadCount(),
                eventType,
                latestMessage
        );
    }

    public String getRoomId() {
        return roomId;
    }

    public void setRoomId(String roomId) {
        this.roomId = roomId;
    }

    public String getCustomerName() {
        return customerName;
    }

    public void setCustomerName(String customerName) {
        this.customerName = customerName;
    }

    public boolean isOnline() {
        return online;
    }

    public void setOnline(boolean online) {
        this.online = online;
    }

    public String getLastMessage() {
        return lastMessage;
    }

    public void setLastMessage(String lastMessage) {
        this.lastMessage = lastMessage;
    }

    public String getLastActivityTime() {
        return lastActivityTime;
    }

    public void setLastActivityTime(String lastActivityTime) {
        this.lastActivityTime = lastActivityTime;
    }

    public long getLastActivityEpoch() {
        return lastActivityEpoch;
    }

    public void setLastActivityEpoch(long lastActivityEpoch) {
        this.lastActivityEpoch = lastActivityEpoch;
    }

    public int getUnreadCount() {
        return unreadCount;
    }

    public void setUnreadCount(int unreadCount) {
        this.unreadCount = unreadCount;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public ChatMessage getLatestMessage() {
        return latestMessage;
    }

    public void setLatestMessage(ChatMessage latestMessage) {
        this.latestMessage = latestMessage;
    }
}
