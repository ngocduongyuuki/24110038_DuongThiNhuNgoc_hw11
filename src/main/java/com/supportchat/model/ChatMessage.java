package com.supportchat.model;

/**
 * Model đại diện cho một tin nhắn (hoặc thông báo hệ thống) trong phiên chat hỗ trợ.
 * Đối tượng này được Jackson tự động chuyển đổi qua lại giữa Java Object và JSON
 * khi đi qua kênh WebSocket (STOMP) hoặc REST API.
 */
public class ChatMessage {

    /** Tên người gửi (ví dụ: "Nguyễn Văn A" hoặc "Nhân viên Hỗ trợ") */
    private String sender;

    /** Nội dung tin nhắn hoặc nội dung thông báo tham gia/rời phòng */
    private String content;

    /** Loại tin nhắn: CHAT, JOIN hoặc LEAVE */
    private MessageType type;

    /** Thời điểm gửi theo định dạng HH:mm:ss (server tự gán để đồng nhất múi giờ) */
    private String timestamp;

    /** Vai trò người gửi: CUSTOMER hoặc SUPPORT */
    private SenderRole role;

    /** Mã phòng chat giúp tách biệt cuộc trò chuyện của từng khách hàng */
    private String roomId;

    /** Constructor mặc định bắt buộc để Jackson có thể deserialize JSON -> Java Object */
    public ChatMessage() {
    }

    public ChatMessage(String sender, String content, MessageType type,
                       String timestamp, SenderRole role, String roomId) {
        this.sender = sender;
        this.content = content;
        this.type = type;
        this.timestamp = timestamp;
        this.role = role;
        this.roomId = roomId;
    }

    public String getSender() {
        return sender;
    }

    public void setSender(String sender) {
        this.sender = sender;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public MessageType getType() {
        return type;
    }

    public void setType(MessageType type) {
        this.type = type;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(String timestamp) {
        this.timestamp = timestamp;
    }

    public SenderRole getRole() {
        return role;
    }

    public void setRole(SenderRole role) {
        this.role = role;
    }

    public String getRoomId() {
        return roomId;
    }

    public void setRoomId(String roomId) {
        this.roomId = roomId;
    }
}
