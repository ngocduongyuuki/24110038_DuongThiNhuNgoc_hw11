package com.supportchat.model;

/**
 * DTO thông báo cập nhật phòng chat được broadcast qua kênh "/topic/support/rooms"
 * (và trả về từ POST /api/rooms/{roomId}/read) để cột danh sách bên trang /support
 * cập nhật trạng thái WAITING/ACTIVE/CLOSED, tin nhắn gần nhất và badge chưa đọc theo thời gian thực.
 */
public class RoomSummary {

    private String roomId;
    private String customerName;
    private RoomStatus status;
    private String lastMessage;
    private String lastUpdated;
    private long lastUpdatedEpoch;
    private int unreadCount;

    /** Loại sự kiện thông báo: NEW_ROOM, NEW_MESSAGE, USER_LEFT, ROOM_UPDATED */
    private String eventType;

    /** Tin nhắn mới nhất liên quan đến sự kiện (có thể null) */
    private ChatMessage latestMessage;

    public RoomSummary() {
    }

    public RoomSummary(String roomId, String customerName, RoomStatus status,
                       String lastMessage, String lastUpdated, long lastUpdatedEpoch,
                       int unreadCount, String eventType, ChatMessage latestMessage) {
        this.roomId = roomId;
        this.customerName = customerName;
        this.status = status;
        this.lastMessage = lastMessage;
        this.lastUpdated = lastUpdated;
        this.lastUpdatedEpoch = lastUpdatedEpoch;
        this.unreadCount = unreadCount;
        this.eventType = eventType;
        this.latestMessage = latestMessage;
    }

    public static RoomSummary fromRoom(ChatRoom room, String eventType, ChatMessage latestMessage) {
        return new RoomSummary(
                room.getRoomId(),
                room.getCustomerName(),
                room.getStatus(),
                room.getLastMessage(),
                room.getLastUpdated(),
                room.getLastUpdatedEpoch(),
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

    public RoomStatus getStatus() {
        return status;
    }

    public void setStatus(RoomStatus status) {
        this.status = status;
    }

    public String getLastMessage() {
        return lastMessage;
    }

    public void setLastMessage(String lastMessage) {
        this.lastMessage = lastMessage;
    }

    public String getLastUpdated() {
        return lastUpdated;
    }

    public void setLastUpdated(String lastUpdated) {
        this.lastUpdated = lastUpdated;
    }

    public long getLastUpdatedEpoch() {
        return lastUpdatedEpoch;
    }

    public void setLastUpdatedEpoch(long lastUpdatedEpoch) {
        this.lastUpdatedEpoch = lastUpdatedEpoch;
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
