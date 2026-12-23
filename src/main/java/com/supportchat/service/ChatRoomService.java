package com.supportchat.service;

import com.supportchat.model.ChatMessage;
import com.supportchat.model.ChatRoom;
import com.supportchat.model.MessageType;
import com.supportchat.model.RoomStatus;
import com.supportchat.model.RoomSummary;
import com.supportchat.model.SenderRole;
import org.springframework.stereotype.Service;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Tầng Service quản lý phòng chat & lịch sử tin nhắn In-Memory (thread-safe).
 *
 * Sử dụng 2 ConcurrentHashMap tách biệt để đảm bảo an toàn đa luồng khi nhiều
 * khách hàng kết nối/gửi tin nhắn đồng thời mà không cần Database:
 * - rooms: lưu metadata và trạng thái từng phòng (WAITING / ACTIVE / CLOSED).
 * - roomMessages: lưu toàn bộ lịch sử ChatMessage theo từng roomId.
 */
@Service
public class ChatRoomService {

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Map<String, ChatRoom> rooms = new ConcurrentHashMap<>();
    private final Map<String, List<ChatMessage>> roomMessages = new ConcurrentHashMap<>();

    /** Kết quả trả về khi có người dùng rời phòng hoặc mất kết nối WebSocket */
    public record LeaveResult(ChatMessage leaveMessage, RoomSummary roomSummary) {
    }

    /**
     * Xử lý sự kiện người dùng (Khách hàng hoặc Nhân viên) tham gia vào phòng chat.
     * - Khách hàng JOIN: tạo phòng trạng thái WAITING (hoặc mở lại nếu trước đó CLOSED).
     * - Nhân viên JOIN: chuyển trạng thái phòng từ WAITING -> ACTIVE và reset unreadCount = 0.
     */
    public RoomSummary registerUserJoin(String roomId, ChatMessage joinMessage) {
        long nowEpoch = System.currentTimeMillis();
        SenderRole role = (joinMessage.getRole() != null) ? joinMessage.getRole() : SenderRole.CUSTOMER;
        String sender = normalizeSender(joinMessage.getSender(), role);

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

        ChatRoom room = getOrCreateRoom(roomId, role == SenderRole.CUSTOMER ? sender : "Khách hàng");
        if (role == SenderRole.CUSTOMER) {
            room.setCustomerName(sender);
            if (room.getStatus() == RoomStatus.CLOSED) {
                room.setStatus(RoomStatus.WAITING);
            }
        } else {
            if (room.getStatus() == RoomStatus.WAITING) {
                room.setStatus(RoomStatus.ACTIVE);
            }
            room.resetUnreadCount();
        }

        appendMessageAndUpdateRoom(room, joinMessage, nowEpoch);

        String eventType = (role == SenderRole.CUSTOMER) ? "NEW_ROOM" : "ROOM_UPDATED";
        return RoomSummary.fromRoom(room, eventType, joinMessage);
    }

    /**
     * Xử lý tin nhắn CHAT mới trong phòng:
     * - Luôn lưu vào roomMessages[roomId] và cập nhật lastMessage / lastUpdated.
     * - Nếu CUSTOMER gửi: tăng unreadCount để hiện badge đỏ phía nhân viên.
     * - Nếu SUPPORT gửi: reset unreadCount = 0 và chuyển sang ACTIVE (nếu phòng chưa CLOSED).
     */
    public RoomSummary processMessage(String roomId, ChatMessage chatMessage) {
        long nowEpoch = System.currentTimeMillis();
        SenderRole role = (chatMessage.getRole() != null) ? chatMessage.getRole() : SenderRole.CUSTOMER;
        String sender = normalizeSender(chatMessage.getSender(), role);

        chatMessage.setRoomId(roomId);
        chatMessage.setSender(sender);
        chatMessage.setRole(role);
        chatMessage.setType(MessageType.CHAT);
        chatMessage.setTimestamp(currentTime());

        ChatRoom room = getOrCreateRoom(roomId, role == SenderRole.CUSTOMER ? sender : "Khách hàng");
        if (role == SenderRole.CUSTOMER) {
            room.setCustomerName(sender);
            if (room.getStatus() == RoomStatus.CLOSED) {
                room.setStatus(RoomStatus.WAITING);
            }
            room.incrementUnreadCount();
        } else {
            if (room.getStatus() != RoomStatus.CLOSED) {
                room.setStatus(RoomStatus.ACTIVE);
            }
            room.resetUnreadCount();
        }

        appendMessageAndUpdateRoom(room, chatMessage, nowEpoch);

        return RoomSummary.fromRoom(room, "NEW_MESSAGE", chatMessage);
    }

    /**
     * Xử lý khi người dùng đóng tab trình duyệt hoặc nhấn rời phòng (SessionDisconnectEvent).
     * - Lưu thông báo LEAVE vào lịch sử roomMessages[roomId].
     * - Chỉ chuyển status -> CLOSED nếu người rời là CUSTOMER (nhân viên rời không đóng phòng khách).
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

        ChatRoom room = rooms.get(roomId);
        if (room != null) {
            if (safeRole == SenderRole.CUSTOMER) {
                room.setStatus(RoomStatus.CLOSED);
            }
            appendMessageAndUpdateRoom(room, leaveMessage, nowEpoch);
            return new LeaveResult(leaveMessage, RoomSummary.fromRoom(room, "USER_LEFT", leaveMessage));
        }

        return new LeaveResult(leaveMessage, null);
    }

    /**
     * Trả về danh sách toàn bộ phòng chat hiện có, sắp xếp theo thời gian cập nhật
     * mới nhất lên đầu (lastUpdatedEpoch giảm dần).
     */
    public List<ChatRoom> getAllRooms() {
        return rooms.values().stream()
                .sorted(Comparator.comparingLong(ChatRoom::getLastUpdatedEpoch).reversed())
                .toList();
    }

    /** Trả về toàn bộ lịch sử tin nhắn (bản sao bất biến) của một phòng theo roomId */
    public List<ChatMessage> getRoomMessages(String roomId) {
        List<ChatMessage> history = roomMessages.get(roomId);
        if (history == null) {
            return List.of();
        }
        return List.copyOf(history);
    }

    /**
     * Đánh dấu phòng đã được nhân viên mở xem:
     * - Reset unreadCount = 0.
     * - Nếu phòng đang WAITING thì chuyển sang ACTIVE để hiển thị "Đang hỗ trợ".
     */
    public Optional<RoomSummary> markRoomAsRead(String roomId) {
        ChatRoom room = rooms.get(roomId);
        if (room == null) {
            return Optional.empty();
        }
        room.resetUnreadCount();
        if (room.getStatus() == RoomStatus.WAITING) {
            room.setStatus(RoomStatus.ACTIVE);
        }
        return Optional.of(RoomSummary.fromRoom(room, "ROOM_UPDATED", null));
    }

    /** Xóa toàn bộ phòng và lịch sử (phục vụ kiểm thử tự động) */
    public void clearAll() {
        rooms.clear();
        roomMessages.clear();
    }

    private ChatRoom getOrCreateRoom(String roomId, String defaultCustomerName) {
        return rooms.computeIfAbsent(roomId, id ->
                new ChatRoom(id, (defaultCustomerName == null || defaultCustomerName.isBlank())
                        ? "Khách hàng" : defaultCustomerName)
        );
    }

    private void appendMessageAndUpdateRoom(ChatRoom room, ChatMessage message, long epochMillis) {
        roomMessages
                .computeIfAbsent(room.getRoomId(), id -> new CopyOnWriteArrayList<>())
                .add(message);
        room.updateLastActivity(message.getContent(), message.getTimestamp(), epochMillis);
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
