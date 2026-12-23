package com.supportchat.controller;

import com.supportchat.model.ChatMessage;
import com.supportchat.model.ChatRoom;
import com.supportchat.model.RoomSummary;
import com.supportchat.service.ChatRoomService;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST Controller đồng bộ dữ liệu ban đầu và lịch sử chat cho giao diện Nhân viên (/support).
 *
 * Giải quyết triệt để 2 vấn đề thực tế:
 * 1. "Nhân viên vào sau không thấy khách cũ": gọi GET /api/rooms để lấy toàn bộ phòng đang chờ/hoạt động.
 * 2. "Chuyển phòng bị mất lịch sử chat": gọi GET /api/rooms/{roomId}/messages khi bấm chọn từng khách.
 */
@RestController
@RequestMapping("/api/rooms")
public class ChatRestController {

    private final ChatRoomService chatRoomService;
    private final SimpMessagingTemplate messagingTemplate;

    public ChatRestController(ChatRoomService chatRoomService,
                              SimpMessagingTemplate messagingTemplate) {
        this.chatRoomService = chatRoomService;
        this.messagingTemplate = messagingTemplate;
    }

    /**
     * GET /api/rooms:
     * Trả về danh sách toàn bộ phòng chat hiện có (sắp xếp theo thời gian cập nhật mới nhất lên đầu).
     */
    @GetMapping
    public List<ChatRoom> getAllRooms() {
        return chatRoomService.getAllRooms();
    }

    /**
     * GET /api/rooms/{roomId}/messages:
     * Trả về toàn bộ lịch sử tin nhắn của phòng để nạp lại khi nhân viên chuyển qua lại giữa các khách.
     */
    @GetMapping("/{roomId}/messages")
    public List<ChatMessage> getRoomMessages(@PathVariable String roomId) {
        return chatRoomService.getRoomMessages(roomId);
    }

    /**
     * POST /api/rooms/{roomId}/read:
     * Reset unreadCount = 0 (và chuyển WAITING -> ACTIVE nếu cần), đồng thời thông báo lại
     * lên kênh /topic/support/rooms để đồng bộ giao diện nếu có nhiều tab nhân viên.
     */
    @PostMapping("/{roomId}/read")
    public ResponseEntity<RoomSummary> markRoomAsRead(@PathVariable String roomId) {
        return chatRoomService.markRoomAsRead(roomId)
                .map(summary -> {
                    messagingTemplate.convertAndSend("/topic/support/rooms", summary);
                    return ResponseEntity.ok(summary);
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
