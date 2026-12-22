package com.supportchat.repository;

import com.supportchat.model.ChatRoom;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tầng Repository (In-Memory):
 * Lưu trữ danh sách các phòng chat và lịch sử tin nhắn tạm thời trong RAM
 * bằng ConcurrentHashMap thay cho cơ sở dữ liệu.
 *
 * Lưu ý: Vì không dùng Database nên khi khởi động lại server, lịch sử tin nhắn sẽ được làm mới.
 * Thiết kế theo tầng Repository giúp dễ dàng thay thế bằng Spring Data JPA/Redis sau này.
 */
@Repository
public class InMemoryChatRepository {

    private final ConcurrentHashMap<String, ChatRoom> rooms = new ConcurrentHashMap<>();

    /** Tìm phòng chat theo roomId */
    public Optional<ChatRoom> findById(String roomId) {
        if (roomId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(rooms.get(roomId));
    }

    /** Lấy phòng đã có hoặc tạo mới một cách an toàn đa luồng */
    public ChatRoom getOrCreate(String roomId, String customerName) {
        return rooms.computeIfAbsent(roomId, id ->
                new ChatRoom(id, (customerName == null || customerName.isBlank()) ? "Khách hàng" : customerName)
        );
    }

    /** Lưu hoặc ghi đè thông tin phòng chat */
    public ChatRoom save(ChatRoom room) {
        rooms.put(room.getRoomId(), room);
        return room;
    }

    /** Lấy toàn bộ các phòng chat đang tồn tại trong bộ nhớ */
    public Collection<ChatRoom> findAll() {
        return rooms.values();
    }

    /** Xóa toàn bộ dữ liệu (tiện cho unit test) */
    public void clear() {
        rooms.clear();
    }
}
