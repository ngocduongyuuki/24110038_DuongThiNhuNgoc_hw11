package com.supportchat.model;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Model lưu thông tin trạng thái của một phòng chat trong bộ nhớ (In-Memory).
 * Lịch sử tin nhắn chi tiết được tách riêng sang Map&lt;String, List&lt;ChatMessage&gt;&gt; roomMessages
 * trong ChatRoomService để JSON trả về từ GET /api/rooms gọn nhẹ và dễ đồng bộ.
 */
public class ChatRoom {

    private final String roomId;
    private volatile String customerName;
    private volatile RoomStatus status;
    private volatile String lastMessage;
    private volatile String lastUpdated;
    private volatile long lastUpdatedEpoch;
    private final AtomicInteger unreadCount = new AtomicInteger(0);

    public ChatRoom(String roomId, String customerName) {
        this.roomId = roomId;
        this.customerName = customerName;
        this.status = RoomStatus.WAITING;
        this.lastMessage = "";
        this.lastUpdated = "";
        this.lastUpdatedEpoch = System.currentTimeMillis();
    }

    /** Cập nhật thông tin hoạt động gần nhất của phòng chat */
    public void updateLastActivity(String messageContent, String formattedTime, long epochMillis) {
        if (messageContent != null && !messageContent.isBlank()) {
            this.lastMessage = messageContent;
        }
        if (formattedTime != null && !formattedTime.isBlank()) {
            this.lastUpdated = formattedTime;
        }
        this.lastUpdatedEpoch = epochMillis;
    }

    public String getRoomId() {
        return roomId;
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

    public String getLastUpdated() {
        return lastUpdated;
    }

    public long getLastUpdatedEpoch() {
        return lastUpdatedEpoch;
    }

    public int getUnreadCount() {
        return unreadCount.get();
    }

    public int incrementUnreadCount() {
        return unreadCount.incrementAndGet();
    }

    public void resetUnreadCount() {
        unreadCount.set(0);
    }
}
