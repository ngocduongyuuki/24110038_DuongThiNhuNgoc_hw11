package com.supportchat.service;

import com.supportchat.model.ChatMessage;
import com.supportchat.model.ChatRoom;
import com.supportchat.model.MessageType;
import com.supportchat.model.RoomSummary;
import com.supportchat.model.SenderRole;
import com.supportchat.repository.InMemoryChatRepository;
import org.springframework.stereotype.Service;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Tầng Service (Nghiệp vụ):
 * Xử lý toàn bộ logic quản lý phòng chat, gắn thời gian gửi, cập nhật trạng thái
 * online/offline, đếm số tin nhắn chưa đọc và lưu lịch sử vào InMemoryChatRepository.
 */
@Service
public class ChatRoomService {

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final InMemoryChatRepository chatRepository;

    public ChatRoomService(InMemoryChatRepository chatRepository) {
        this.chatRepository = chatRepository;
    }

    /**
     * Kết quả trả về khi có người dùng rời phòng hoặc mất kết nối WebSocket.
     */
    public record LeaveResult(ChatMessage leaveMessage, RoomSummary roomSummary) {
    }

    /**
     * Xử lý sự kiện người dùng (Khách hàng hoặc Nhân viên) tham gia vào một phòng chat.
     */
    public RoomSummary registerUserJoin(String roomId, ChatMessage joinMessage) {
        long nowEpoch = System.currentTimeMillis();
        String sender = normalizeSender(joinMessage.getSender(), joinMessage.getRole());
        SenderRole role = joinMessage.getRole() != null ? joinMessage.getRole() : SenderRole.CUSTOMER;

        joinMessage.setRoomId(roomId);
        joinMessage.setSender(sender);
        joinMessage.setRole(role);
        joinMessage.setType(MessageType.JOIN);
        if (joinMessage.getTimestamp() == null || joinMessage.getTimestamp().isBlank()) {
            joinMessage.setTimestamp(currentTime());
        }
        if (joinMessage.getContent() == null || joinMessage.getContent().isBlank()) {
            joinMessage.setContent(sender + " đã tham gia cuộc trò chuyện.");
        }

        ChatRoom room = chatRepository.getOrCreate(roomId, role == SenderRole.CUSTOMER ? sender : "Khách hàng");
        if (role == SenderRole.CUSTOMER) {
            room.setCustomerName(sender);
            room.setOnline(true);
        }
        room.addMessage(joinMessage, nowEpoch);

        String eventType = (role == SenderRole.CUSTOMER) ? "NEW_ROOM" : "ROOM_UPDATED";
        return RoomSummary.fromRoom(room, eventType, joinMessage);
    }

    /**
     * Xử lý khi có một tin nhắn CHAT mới được gửi vào phòng.
     * - Nếu Khách hàng gửi: tăng số tin chưa đọc (unreadCount) để hiển thị badge đỏ bên /support.
     * - Nếu Nhân viên trả lời: đặt lại unreadCount về 0.
     */
    public RoomSummary processMessage(String roomId, ChatMessage chatMessage) {
        long nowEpoch = System.currentTimeMillis();
        SenderRole role = chatMessage.getRole() != null ? chatMessage.getRole() : SenderRole.CUSTOMER;
        String sender = normalizeSender(chatMessage.getSender(), role);

        chatMessage.setRoomId(roomId);
        chatMessage.setSender(sender);
        chatMessage.setRole(role);
        chatMessage.setType(MessageType.CHAT);
        chatMessage.setTimestamp(currentTime());

        ChatRoom room = chatRepository.getOrCreate(roomId, role == SenderRole.CUSTOMER ? sender : "Khách hàng");
        if (role == SenderRole.CUSTOMER) {
            room.setCustomerName(sender);
            room.setOnline(true);
            room.incrementUnreadCount();
        } else {
            room.resetUnreadCount();
        }
        room.addMessage(chatMessage, nowEpoch);

        return RoomSummary.fromRoom(room, "NEW_MESSAGE", chatMessage);
    }

    /**
     * Xử lý khi người dùng đóng tab/trình duyệt hoặc nhấn rời phòng (SessionDisconnectEvent).
     * Chỉ đánh dấu phòng offline nếu người rời đi là CUSTOMER (nhân viên rời không làm khách offline).
     */
    public LeaveResult handleUserLeave(String roomId, String sender, SenderRole role) {
        long nowEpoch = System.currentTimeMillis();
        SenderRole safeRole = (role != null) ? role : SenderRole.CUSTOMER;
        String safeSender = normalizeSender(sender, safeRole);

        ChatMessage leaveMessage = new ChatMessage(
                safeSender,
                safeSender + " đã rời khỏi cuộc trò chuyện.",
                MessageType.LEAVE,
                currentTime(),
                safeRole,
                roomId
        );

        Optional<ChatRoom> roomOpt = chatRepository.findById(roomId);
        if (roomOpt.isPresent()) {
            ChatRoom room = roomOpt.get();
            if (safeRole == SenderRole.CUSTOMER) {
                room.setOnline(false);
            }
            room.addMessage(leaveMessage, nowEpoch);
            return new LeaveResult(leaveMessage, RoomSummary.fromRoom(room, "USER_LEFT", leaveMessage));
        }

        return new LeaveResult(leaveMessage, null);
    }

    /**
     * Lấy danh sách tóm tắt các phòng chat để hiển thị bên cột trái trang /support.
     * Ưu tiên phòng đang Online lên trước, sau đó sắp xếp theo thời gian hoạt động mới nhất.
     */
    public List<RoomSummary> getAllRoomSummaries() {
        return chatRepository.findAll().stream()
                .sorted(Comparator
                        .comparing(ChatRoom::isOnline).reversed()
                        .thenComparing(Comparator.comparingLong(ChatRoom::getLastActivityEpoch).reversed()))
                .map(room -> RoomSummary.fromRoom(room, "ROOM_UPDATED", null))
                .toList();
    }

    /** Lấy lịch sử tin nhắn của một phòng cụ thể */
    public List<ChatMessage> getRoomMessages(String roomId) {
        return chatRepository.findById(roomId)
                .map(ChatRoom::getMessages)
                .orElse(List.of());
    }

    /** Đánh dấu phòng đã được nhân viên hỗ trợ đọc (reset badge số tin chưa đọc về 0) */
    public Optional<RoomSummary> markRoomAsRead(String roomId) {
        return chatRepository.findById(roomId).map(room -> {
            room.resetUnreadCount();
            return RoomSummary.fromRoom(room, "ROOM_UPDATED", null);
        });
    }

    private String currentTime() {
        return LocalTime.now().format(TIME_FORMATTER);
    }

    private String normalizeSender(String sender, SenderRole role) {
        if (sender != null && !sender.isBlank()) {
            return sender.trim();
        }
        return (role == SenderRole.SUPPORT) ? "Nhân viên Hỗ trợ" : "Khách hàng";
    }
}
