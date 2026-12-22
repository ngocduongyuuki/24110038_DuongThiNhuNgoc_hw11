package com.supportchat.model;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Model lưu trạng thái và lịch sử tin nhắn tạm thời trong bộ nhớ (In-Memory)
 * cho từng phòng chat của khách hàng.
 *
 * Sử dụng CopyOnWriteArrayList và AtomicInteger để đảm bảo an toàn đa luồng
 * (thread-safe) khi nhiều WebSocket frame gửi đến server cùng lúc.
 */
public class ChatRoom {

    private final String roomId;
    private volatile String customerName;
    private volatile boolean online;
    private volatile String lastMessage;
    private volatile String lastActivityTime;
    private volatile long lastActivityEpoch;
    private final AtomicInteger unreadCount = new AtomicInteger(0);
    private final CopyOnWriteArrayList<ChatMessage> messages = new CopyOnWriteArrayList<>();

    public ChatRoom(String roomId, String customerName) {
        this.roomId = roomId;
        this.customerName = customerName;
        this.online = true;
        this.lastMessage = "";
        this.lastActivityTime = "";
        this.lastActivityEpoch = System.currentTimeMillis();
    }

    /** Thêm một tin nhắn mới vào lịch sử phòng và cập nhật thông tin hoạt động gần nhất */
    public void addMessage(ChatMessage message, long epochMillis) {
        messages.add(message);
        if (message.getContent() != null && !message.getContent().isBlank()) {
            this.lastMessage = message.getContent();
        }
        if (message.getTimestamp() != null && !message.getTimestamp().isBlank()) {
            this.lastActivityTime = message.getTimestamp();
        }
        this.lastActivityEpoch = epochMillis;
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

    public boolean isOnline() {
        return online;
    }

    public void setOnline(boolean online) {
        this.online = online;
    }

    public String getLastMessage() {
        return lastMessage;
    }

    public String getLastActivityTime() {
        return lastActivityTime;
    }

    public long getLastActivityEpoch() {
        return lastActivityEpoch;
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

    public List<ChatMessage> getMessages() {
        return List.copyOf(messages);
    }
}
