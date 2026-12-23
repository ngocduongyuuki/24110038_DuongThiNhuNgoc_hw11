package com.supportchat.model;

/**
 * Enum biểu diễn trạng thái vòng đời của một phòng chat hỗ trợ khách hàng.
 * - WAITING: Khách hàng vừa kết nối / đang chờ nhân viên hỗ trợ.
 * - ACTIVE: Nhân viên hỗ trợ đã mở phòng và đang trao đổi với khách hàng.
 * - CLOSED: Khách hàng đã rời phòng hoặc đóng tab trình duyệt.
 */
public enum RoomStatus {
    WAITING,
    ACTIVE,
    CLOSED
}
