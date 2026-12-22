package com.supportchat.controller;

import com.supportchat.model.ChatMessage;
import com.supportchat.model.RoomSummary;
import com.supportchat.model.SenderRole;
import com.supportchat.service.ChatRoomService;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;
import java.util.Map;

/**
 * Controller xử lý cả:
 * 1. Các bản tin WebSocket STOMP (@MessageMapping) để trao đổi tin nhắn thời gian thực.
 * 2. Các REST API phụ trợ (@GetMapping/@PostMapping) giúp trang /support tải lại danh sách
 *    phòng và lịch sử tin nhắn đã lưu tạm trong bộ nhớ khi mở tab sau khách hàng.
 */
@Controller
public class ChatController {

    private final SimpMessagingTemplate messagingTemplate;
    private final ChatRoomService chatRoomService;

    public ChatController(SimpMessagingTemplate messagingTemplate,
                          ChatRoomService chatRoomService) {
        this.messagingTemplate = messagingTemplate;
        this.chatRoomService = chatRoomService;
    }

    /**
     * Nhận tin nhắn chat từ client gửi tới "/app/chat.sendMessage/{roomId}".
     * Sau khi xử lý & lưu lịch sử vào In-Memory Repository:
     * - Broadcast tin nhắn tới tất cả người đang ở trong phòng qua "/topic/room/{roomId}".
     * - Thông báo cập nhật danh sách phòng (tin mới, badge chưa đọc) tới "/topic/support/notifications".
     */
    @MessageMapping("/chat.sendMessage/{roomId}")
    public void sendMessage(@DestinationVariable String roomId,
                            @Payload ChatMessage chatMessage) {
        if (chatMessage.getContent() == null || chatMessage.getContent().isBlank()) {
            return;
        }

        RoomSummary summary = chatRoomService.processMessage(roomId, chatMessage);

        // Gửi tin nhắn đến tất cả client đã subscribe phòng này
        messagingTemplate.convertAndSend("/topic/room/" + roomId, chatMessage);

        // Gửi thông báo cập nhật danh sách khách hàng cho giao diện Nhân viên hỗ trợ
        messagingTemplate.convertAndSend("/topic/support/notifications", summary);
    }

    /**
     * Nhận yêu cầu tham gia phòng chat từ client gửi tới "/app/chat.addUser/{roomId}".
     * - Lưu thông tin người dùng (username, roomId, role) vào sessionAttributes của WebSocket session
     *   để WebSocketEventListener có thể phát sự kiện LEAVE khi người dùng đóng tab đột ngột.
     * - Gửi thông báo JOIN tới "/topic/room/{roomId}".
     * - Gửi thông báo có khách hàng mới / phòng cập nhật tới "/topic/support/notifications".
     */
    @MessageMapping("/chat.addUser/{roomId}")
    public void addUser(@DestinationVariable String roomId,
                        @Payload ChatMessage chatMessage,
                        SimpMessageHeaderAccessor headerAccessor) {
        SenderRole role = (chatMessage.getRole() != null) ? chatMessage.getRole() : SenderRole.CUSTOMER;
        chatMessage.setRole(role);

        RoomSummary summary = chatRoomService.registerUserJoin(roomId, chatMessage);

        // Lưu thông tin định danh vào WebSocket Session Attributes (an toàn null-check)
        Map<String, Object> sessionAttributes = headerAccessor.getSessionAttributes();
        if (sessionAttributes != null) {
            sessionAttributes.put("username", chatMessage.getSender());
            sessionAttributes.put("roomId", roomId);
            sessionAttributes.put("role", role.name());
        }

        // Broadcast thông báo người dùng đã tham gia vào phòng
        messagingTemplate.convertAndSend("/topic/room/" + roomId, chatMessage);

        // Thông báo tới màn hình Nhân viên hỗ trợ để tự động thêm/cập nhật khách hàng ở cột trái
        messagingTemplate.convertAndSend("/topic/support/notifications", summary);
    }

    /**
     * REST API: Trả về danh sách tất cả các phòng chat hiện có trong bộ nhớ
     * (dùng khi trang /support vừa mở lần đầu hoặc nhấn tải lại trang).
     */
    @GetMapping("/api/rooms")
    @ResponseBody
    public List<RoomSummary> getRooms() {
        return chatRoomService.getAllRoomSummaries();
    }

    /**
     * REST API: Trả về lịch sử tin nhắn của một phòng cụ thể khi nhân viên click chọn khách hàng.
     */
    @GetMapping("/api/rooms/{roomId}/messages")
    @ResponseBody
    public List<ChatMessage> getRoomMessages(@PathVariable String roomId) {
        return chatRoomService.getRoomMessages(roomId);
    }

    /**
     * REST API: Đánh dấu phòng đã được nhân viên đọc (reset badge số tin nhắn chưa đọc về 0).
     */
    @PostMapping("/api/rooms/{roomId}/read")
    @ResponseBody
    public ResponseEntity<RoomSummary> markRoomAsRead(@PathVariable String roomId) {
        return chatRoomService.markRoomAsRead(roomId)
                .map(summary -> {
                    messagingTemplate.convertAndSend("/topic/support/notifications", summary);
                    return ResponseEntity.ok(summary);
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
