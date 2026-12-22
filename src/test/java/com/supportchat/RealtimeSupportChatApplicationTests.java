package com.supportchat;

import com.supportchat.model.ChatMessage;
import com.supportchat.model.MessageType;
import com.supportchat.model.RoomSummary;
import com.supportchat.model.SenderRole;
import com.supportchat.repository.InMemoryChatRepository;
import com.supportchat.service.ChatRoomService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm thử tích hợp các endpoint HTTP/Thymeleaf/SockJS và kiểm thử nghiệp vụ ChatRoomService.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RealtimeSupportChatApplicationTests {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ChatRoomService chatRoomService;

    @Autowired
    private InMemoryChatRepository chatRepository;

    @BeforeEach
    void setUp() {
        chatRepository.clear();
    }

    @Test
    void customerPagesShouldReturnOk() {
        ResponseEntity<String> rootResp = restTemplate.getForEntity("/", String.class);
        assertThat(rootResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(rootResp.getBody()).contains("SupportDesk Live Chat");
        assertThat(rootResp.getBody()).contains("Dương Thị Như Ngọc");

        ResponseEntity<String> customerResp = restTemplate.getForEntity("/customer", String.class);
        assertThat(customerResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(customerResp.getBody()).contains("customer-chat.js");
    }

    @Test
    void supportPagesShouldReturnOk() {
        ResponseEntity<String> supportResp = restTemplate.getForEntity("/support", String.class);
        assertThat(supportResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(supportResp.getBody()).contains("support-chat.js");

        ResponseEntity<String> adminResp = restTemplate.getForEntity("/admin", String.class);
        assertThat(adminResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(adminResp.getBody()).contains("Khách hàng");
    }

    @Test
    void sockJsInfoEndpointShouldBeAvailable() {
        ResponseEntity<String> resp = restTemplate.getForEntity("/ws/info", String.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).contains("\"websocket\":true");
    }

    @Test
    void apiRoomsShouldReturnOk() {
        ResponseEntity<String> resp = restTemplate.getForEntity("/api/rooms", String.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isEqualTo("[]");
    }

    @Test
    void chatRoomServiceFullLifecycle() {
        String roomId = "ROOM-TEST";

        // 1. Khách hàng tham gia phòng
        ChatMessage joinMsg = new ChatMessage("Minh Anh", null, MessageType.JOIN, null, SenderRole.CUSTOMER, roomId);
        RoomSummary joinSummary = chatRoomService.registerUserJoin(roomId, joinMsg);
        assertThat(joinSummary.isOnline()).isTrue();
        assertThat(joinSummary.getEventType()).isEqualTo("NEW_ROOM");
        assertThat(joinMsg.getTimestamp()).isNotBlank();

        // 2. Khách hàng gửi 2 tin nhắn -> unreadCount phải tăng lên 2
        chatRoomService.processMessage(roomId,
                new ChatMessage("Minh Anh", "Xin chào shop!", MessageType.CHAT, null, SenderRole.CUSTOMER, roomId));
        RoomSummary afterCustomerMsg = chatRoomService.processMessage(roomId,
                new ChatMessage("Minh Anh", "Mình cần hỏi đơn hàng.", MessageType.CHAT, null, SenderRole.CUSTOMER, roomId));
        assertThat(afterCustomerMsg.getUnreadCount()).isEqualTo(2);

        // 3. Nhân viên hỗ trợ trả lời -> unreadCount reset về 0
        RoomSummary afterSupportReply = chatRoomService.processMessage(roomId,
                new ChatMessage("Nhân viên A", "Chào bạn, mình kiểm tra ngay nhé!", MessageType.CHAT, null, SenderRole.SUPPORT, roomId));
        assertThat(afterSupportReply.getUnreadCount()).isZero();

        // 4. Nhân viên rời đi không làm khách hàng offline
        ChatRoomService.LeaveResult supportLeave = chatRoomService.handleUserLeave(roomId, "Nhân viên A", SenderRole.SUPPORT);
        assertThat(supportLeave.roomSummary().isOnline()).isTrue();
        assertThat(supportLeave.leaveMessage().getType()).isEqualTo(MessageType.LEAVE);

        // 5. Khách hàng ngắt kết nối -> phòng chuyển sang offline và sinh thông báo LEAVE
        ChatRoomService.LeaveResult customerLeave = chatRoomService.handleUserLeave(roomId, "Minh Anh", SenderRole.CUSTOMER);
        assertThat(customerLeave.roomSummary().isOnline()).isFalse();
        assertThat(customerLeave.leaveMessage().getType()).isEqualTo(MessageType.LEAVE);

        // Tổng cộng: 1 JOIN + 3 CHAT + 2 LEAVE = 6 bản ghi lịch sử
        List<ChatMessage> history = chatRoomService.getRoomMessages(roomId);
        assertThat(history).hasSize(6);
    }
}
