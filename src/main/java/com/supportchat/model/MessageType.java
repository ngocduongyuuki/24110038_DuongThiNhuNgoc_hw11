package com.supportchat.model;

/**
 * Enum phân loại các loại thông điệp trao đổi qua WebSocket STOMP.
 * - CHAT: Tin nhắn trò chuyện thông thường giữa khách hàng và nhân viên hỗ trợ.
 * - JOIN: Thông báo hệ thống khi có người tham gia phòng chat.
 * - LEAVE: Thông báo hệ thống khi có người rời phòng hoặc đóng tab trình duyệt.
 */
public enum MessageType {
    CHAT,
    JOIN,
    LEAVE
}
