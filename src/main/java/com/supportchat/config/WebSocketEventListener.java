package com.supportchat.config;

import com.supportchat.model.SenderRole;
import com.supportchat.service.ChatRoomService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.util.Map;

/**
 * Lắng nghe sự kiện ngắt kết nối WebSocket (SessionDisconnectEvent).
 *
 * Khi khách hàng đóng tab trình duyệt, nhấn "Kết thúc" hoặc mất kết nối:
 * 1. Cập nhật trạng thái phòng thành CLOSED và lưu thông báo LEAVE vào lịch sử.
 * 2. Broadcast thông báo LEAVE vào đúng phòng "/topic/room/{roomId}".
 * 3. Broadcast cập nhật phòng lên "/topic/support/rooms" để cột trái của nhân viên chuyển sang "Đã rời".
 */
@Component
public class WebSocketEventListener {

    private static final Logger log = LoggerFactory.getLogger(WebSocketEventListener.class);
    private static final String SUPPORT_ROOMS_TOPIC = "/topic/support/rooms";

    private final SimpMessageSendingOperations messagingTemplate;
    private final ChatRoomService chatRoomService;

    public WebSocketEventListener(SimpMessageSendingOperations messagingTemplate,
                                  ChatRoomService chatRoomService) {
        this.messagingTemplate = messagingTemplate;
        this.chatRoomService = chatRoomService;
    }

    @EventListener
    public void handleWebSocketDisconnectListener(SessionDisconnectEvent event) {
        StompHeaderAccessor headerAccessor = StompHeaderAccessor.wrap(event.getMessage());
        Map<String, Object> sessionAttributes = headerAccessor.getSessionAttributes();

        if (sessionAttributes == null) {
            return;
        }

        String username = (String) sessionAttributes.get("username");
        String roomId = (String) sessionAttributes.get("roomId");
        String roleStr = (String) sessionAttributes.get("role");

        if (username == null || roomId == null) {
            return;
        }

        SenderRole role = parseRole(roleStr);
        log.info("Người dùng '{}' ({}) đã ngắt kết nối khỏi phòng '{}'", username, role, roomId);

        ChatRoomService.LeaveResult leaveResult = chatRoomService.handleUserLeave(roomId, username, role);

        // 1. Broadcast thông báo LEAVE vào đúng phòng chat
        messagingTemplate.convertAndSend("/topic/room/" + roomId, leaveResult.leaveMessage());

        // 2. Gửi cập nhật trạng thái phòng (CLOSED nếu khách rời) lên kênh chung /topic/support/rooms
        if (leaveResult.roomSummary() != null) {
            messagingTemplate.convertAndSend(SUPPORT_ROOMS_TOPIC, leaveResult.roomSummary());
        }
    }

    private SenderRole parseRole(String roleStr) {
        if (roleStr == null) {
            return SenderRole.CUSTOMER;
        }
        try {
            return SenderRole.valueOf(roleStr);
        } catch (IllegalArgumentException ex) {
            return SenderRole.CUSTOMER;
        }
    }
}
