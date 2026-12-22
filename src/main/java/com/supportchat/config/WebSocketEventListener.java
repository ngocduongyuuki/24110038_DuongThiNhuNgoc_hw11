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
 * Lắng nghe các sự kiện vòng đời kết nối WebSocket (Spring ApplicationEvent).
 *
 * Khi người dùng đóng tab trình duyệt, nhấn thoát hoặc mất mạng, Spring tự động phát sinh
 * sự kiện SessionDisconnectEvent. Lớp này đọc lại thông tin đã lưu trong WebSocket Session
 * (từ lúc client gọi /app/chat.addUser/{roomId}) để tự động phát thông báo LEAVE tới phòng chat
 * và cập nhật trạng thái Offline cho nhân viên hỗ trợ.
 */
@Component
public class WebSocketEventListener {

    private static final Logger log = LoggerFactory.getLogger(WebSocketEventListener.class);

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

        // 1. Broadcast thông báo LEAVE vào đúng phòng chat để bên còn lại nhìn thấy ngay
        messagingTemplate.convertAndSend("/topic/room/" + roomId, leaveResult.leaveMessage());

        // 2. Gửi cập nhật trạng thái phòng (online/offline, tin nhắn cuối) cho trang nhân viên hỗ trợ
        if (leaveResult.roomSummary() != null) {
            messagingTemplate.convertAndSend("/topic/support/notifications", leaveResult.roomSummary());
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
