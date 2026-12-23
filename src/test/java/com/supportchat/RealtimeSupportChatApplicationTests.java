package com.supportchat;

import com.supportchat.model.ChatMessage;
import com.supportchat.model.ChatRoom;
import com.supportchat.model.MessageType;
import com.supportchat.model.RoomStatus;
import com.supportchat.model.RoomSummary;
import com.supportchat.model.SenderRole;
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
 * Kiểm thử tích hợp các trang Thymeleaf, SockJS endpoint, REST API đồng bộ đa phòng
 * (ChatRestController) và nghiệp vụ vòng đời phòng trong ChatRoomService.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RealtimeSupportChatApplicationTests {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ChatRoomService chatRoomService;

    @BeforeEach
    void setUp() {
        chatRoomService.clearAll();
    }

    @Test
    void landingPageShouldReturnOk() {
        ResponseEntity<String> rootResp = restTemplate.getForEntity("/", String.class);
        assertThat(rootResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(rootResp.getBody()).contains("YUMORSKY");
        assertThat(rootResp.getBody()).contains("Sẵn sàng cho chuyến bay của bạn?");
        assertThat(rootResp.getBody()).contains("Tư vấn khách hàng");
        assertThat(rootResp.getBody()).contains("Nhân viên hỗ trợ");
        assertThat(rootResp.getBody()).contains("Dương Thị Như Ngọc");
    }

    @Test
    void customerPagesShouldReturnOk() {
        ResponseEntity<String> customerResp = restTemplate.getForEntity("/customer", String.class);
        assertThat(customerResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(customerResp.getBody()).contains("YUMORSKY");
        assertThat(customerResp.getBody()).contains("customer-chat.js");
    }

    @Test
    void supportPagesShouldReturnOk() {
        ResponseEntity<String> supportResp = restTemplate.getForEntity("/support", String.class);
        assertThat(supportResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(supportResp.getBody()).contains("Trung tâm Hỗ trợ Bay");
        assertThat(supportResp.getBody()).contains("support-chat.js");
        assertThat(supportResp.getBody()).contains("/topic/support/rooms");

        ResponseEntity<String> adminResp = restTemplate.getForEntity("/admin", String.class);
        assertThat(adminResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(adminResp.getBody()).contains("Trung tâm Hỗ trợ Bay");
    }

    @Test
    void sockJsInfoEndpointShouldBeAvailable() {
        ResponseEntity<String> resp = restTemplate.getForEntity("/ws/info", String.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).contains("\"websocket\":true");
    }

    @Test
    void apiRoomsShouldReturnEmptyArrayInitially() {
        ResponseEntity<String> resp = restTemplate.getForEntity("/api/rooms", String.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isEqualTo("[]");
    }

    @Test
    void chatRoomServiceFullLifecycle() {
        String roomId = "ROOM-TEST";

        // 1. Khách hàng tham gia phòng -> trạng thái WAITING
        ChatMessage joinMsg = new ChatMessage("Minh Anh", null, MessageType.JOIN, null, SenderRole.CUSTOMER, roomId);
        RoomSummary joinSummary = chatRoomService.registerUserJoin(roomId, joinMsg);
        assertThat(joinSummary.getStatus()).isEqualTo(RoomStatus.WAITING);
        assertThat(joinSummary.getEventType()).isEqualTo("NEW_ROOM");
        assertThat(joinMsg.getTimestamp()).isNotBlank();

        // 2. Khách hàng gửi 2 tin nhắn -> unreadCount phải tăng lên 2
        chatRoomService.processMessage(roomId,
                new ChatMessage("Minh Anh", "Xin chào shop!", MessageType.CHAT, null, SenderRole.CUSTOMER, roomId));
        RoomSummary afterCustomerMsg = chatRoomService.processMessage(roomId,
                new ChatMessage("Minh Anh", "Mình cần hỏi đơn hàng.", MessageType.CHAT, null, SenderRole.CUSTOMER, roomId));
        assertThat(afterCustomerMsg.getUnreadCount()).isEqualTo(2);
        assertThat(afterCustomerMsg.getStatus()).isEqualTo(RoomStatus.WAITING);

        // 3. Nhân viên hỗ trợ trả lời -> unreadCount reset về 0 và trạng thái ACTIVE
        RoomSummary afterSupportReply = chatRoomService.processMessage(roomId,
                new ChatMessage("Nhân viên A", "Chào bạn, mình kiểm tra ngay nhé!", MessageType.CHAT, null, SenderRole.SUPPORT, roomId));
        assertThat(afterSupportReply.getUnreadCount()).isZero();
        assertThat(afterSupportReply.getStatus()).isEqualTo(RoomStatus.ACTIVE);

        // 4. Nhân viên rời đi không đóng phòng khách hàng
        ChatRoomService.LeaveResult supportLeave = chatRoomService.handleUserLeave(roomId, "Nhân viên A", SenderRole.SUPPORT);
        assertThat(supportLeave.roomSummary().getStatus()).isEqualTo(RoomStatus.ACTIVE);
        assertThat(supportLeave.leaveMessage().getType()).isEqualTo(MessageType.LEAVE);

        // 5. Khách hàng ngắt kết nối -> phòng chuyển sang CLOSED và sinh thông báo LEAVE
        ChatRoomService.LeaveResult customerLeave = chatRoomService.handleUserLeave(roomId, "Minh Anh", SenderRole.CUSTOMER);
        assertThat(customerLeave.roomSummary().getStatus()).isEqualTo(RoomStatus.CLOSED);
        assertThat(customerLeave.leaveMessage().getType()).isEqualTo(MessageType.LEAVE);

        // Tổng cộng: 1 JOIN + 3 CHAT + 2 LEAVE = 6 bản ghi lịch sử
        List<ChatMessage> history = chatRoomService.getRoomMessages(roomId);
        assertThat(history).hasSize(6);
    }

    @Test
    void multipleCustomersBeforeSupportJoinsShouldSyncWithoutMixingHistory() throws InterruptedException {
        // Khách A và Khách B vào trước khi nhân viên mở /support
        chatRoomService.registerUserJoin("ROOM-A",
                new ChatMessage("Khách A", null, MessageType.JOIN, null, SenderRole.CUSTOMER, "ROOM-A"));
        chatRoomService.processMessage("ROOM-A",
                new ChatMessage("Khách A", "Tin nhắn của Khách A", MessageType.CHAT, null, SenderRole.CUSTOMER, "ROOM-A"));

        Thread.sleep(15); // Đảm bảo lastUpdatedEpoch của Khách B mới hơn Khách A

        chatRoomService.registerUserJoin("ROOM-B",
                new ChatMessage("Khách B", null, MessageType.JOIN, null, SenderRole.CUSTOMER, "ROOM-B"));
        chatRoomService.processMessage("ROOM-B",
                new ChatMessage("Khách B", "Tin nhắn của Khách B", MessageType.CHAT, null, SenderRole.CUSTOMER, "ROOM-B"));

        // 1. GET /api/rooms phải trả về đủ cả 2 khách, Khách B mới nhất nằm đầu
        ResponseEntity<ChatRoom[]> roomsResp = restTemplate.getForEntity("/api/rooms", ChatRoom[].class);
        assertThat(roomsResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(roomsResp.getBody()).isNotNull().hasSize(2);
        assertThat(roomsResp.getBody()[0].getRoomId()).isEqualTo("ROOM-B");
        assertThat(roomsResp.getBody()[1].getRoomId()).isEqualTo("ROOM-A");

        // 2. Lịch sử từng phòng tách biệt hoàn toàn
        ResponseEntity<String> histA = restTemplate.getForEntity("/api/rooms/ROOM-A/messages", String.class);
        assertThat(histA.getBody()).contains("Tin nhắn của Khách A").doesNotContain("Khách B");

        ResponseEntity<String> histB = restTemplate.getForEntity("/api/rooms/ROOM-B/messages", String.class);
        assertThat(histB.getBody()).contains("Tin nhắn của Khách B").doesNotContain("Khách A");

        // 3. POST /api/rooms/ROOM-A/read -> unreadCount = 0 và status chuyển WAITING -> ACTIVE
        ResponseEntity<RoomSummary> readResp = restTemplate.postForEntity("/api/rooms/ROOM-A/read", null, RoomSummary.class);
        assertThat(readResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(readResp.getBody()).isNotNull();
        assertThat(readResp.getBody().getUnreadCount()).isZero();
        assertThat(readResp.getBody().getStatus()).isEqualTo(RoomStatus.ACTIVE);
    }
}
