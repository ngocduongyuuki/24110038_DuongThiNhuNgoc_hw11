package com.supportchat.controller;

import com.supportchat.model.ChatMessage;
import com.supportchat.model.RoomSummary;
import com.supportchat.model.SenderRole;
import com.supportchat.service.ChatRoomService;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.util.Map;

/**
 * Controller xử lý các bản tin WebSocket STOMP thời gian thực trên 2 kênh tách biệt:
 * 1. "/topic/room/{roomId}": Kênh chat riêng 1-1 giữa đúng Khách hàng đó và Nhân viên.
 * 2. "/topic/support/rooms": Kênh thông báo chung cho Nhân viên để cập nhật danh sách phòng real-time.
 *
 * (Các REST API đồng bộ danh sách phòng / lịch sử tin nhắn đã được tách sang ChatRestController.)
 */
@Controller
public class ChatController {

    private static final String SUPPORT_ROOMS_TOPIC = "/topic/support/rooms";

    private final SimpMessagingTemplate messagingTemplate;
    private final ChatRoomService chatRoomService;

    public ChatController(SimpMessagingTemplate messagingTemplate,
                          ChatRoomService chatRoomService) {
        this.messagingTemplate = messagingTemplate;
        this.chatRoomService = chatRoomService;
    }

    /**
     * Nhận tin nhắn chat gửi lên "/app/chat.sendMessage/{roomId}".
     * - Lưu vào roomMessages[roomId] và cập nhật trạng thái/unreadCount của phòng.
     * - Broadcast nội dung tin nhắn tới đúng phòng "/topic/room/{roomId}".
     * - Broadcast object RoomSummary lên "/topic/support/rooms" để cột trái nhân viên đẩy khách lên đầu.
     */
    @MessageMapping("/chat.sendMessage/{roomId}")
    public void sendMessage(@DestinationVariable String roomId,
                            @Payload ChatMessage chatMessage) {
        if (chatMessage.getContent() == null || chatMessage.getContent().isBlank()) {
            return;
        }

        RoomSummary summary = chatRoomService.processMessage(roomId, chatMessage);

        // Kênh 1: chỉ gửi nội dung tin nhắn cho đúng phòng chat
        messagingTemplate.convertAndSend("/topic/room/" + roomId, chatMessage);

        // Kênh 2: gửi cập nhật tóm tắt phòng cho màn hình danh sách của nhân viên
        messagingTemplate.convertAndSend(SUPPORT_ROOMS_TOPIC, summary);
    }

    /**
     * Nhận sự kiện tham gia phòng chat gửi lên "/app/chat.addUser/{roomId}".
     * - Lưu username, roomId, role vào sessionAttributes để WebSocketEventListener phát LEAVE khi đóng tab.
     * - Broadcast thông báo JOIN vào "/topic/room/{roomId}".
     * - Broadcast cập nhật phòng lên "/topic/support/rooms" (khách mới hiện ngay ở cột trái với status WAITING).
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

        // Kênh 1: thông báo trong phòng
        messagingTemplate.convertAndSend("/topic/room/" + roomId, chatMessage);

        // Kênh 2: cập nhật danh sách phòng real-time cho nhân viên
        messagingTemplate.convertAndSend(SUPPORT_ROOMS_TOPIC, summary);
    }
}
