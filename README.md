# YUMORSKY — Real-time Customer Support Chat

> **Bài tập môn Lập trình Web**  
> **Chủ đề:** Tư vấn Du lịch Hàng không (YUMORSKY — Airline Travel Support) thời gian thực bằng Spring Boot WebSocket (STOMP + SockJS).  
> **Sinh viên thực hiện:** Dương Thị Như Ngọc — **MSSV:** 24110038

---

## 1. Giới thiệu & Công nghệ sử dụng

**YUMORSKY** cho phép **1 nhân viên hỗ trợ đồng thời nhiều hành khách** trên các phòng chat tách biệt (`roomId`) theo thời gian thực: hỗ trợ vé máy bay, hành lý, đổi lịch bay 24/7, tự động đồng bộ khách vào trước qua REST API và giữ nguyên lịch sử khi chuyển phòng.

| Thành phần | Công nghệ / Thư viện |
|---|---|
| Ngôn ngữ & Build | Java 17+, Maven |
| Backend | Spring Boot 3.5.16 (`web`, `websocket`, `thymeleaf`) |
| Giao tiếp Real-time | WebSocket, STOMP, SockJS |
| Lưu trữ In-Memory | `ConcurrentHashMap` (`rooms` & `roomMessages`) — chạy ngay không cần DB |
| Frontend | Thymeleaf, Bootstrap 5.3.3, Bootstrap Icons, Google Font `Be Vietnam Pro` |
| Client JS (CDN) | `sockjs-client@1.6.1`, `stompjs@2.3.3` |

---

## 2. Cấu trúc thư mục (Kiến trúc 3 tầng)

```text
24110038_DuongThiNhuNgoc_hw11/
├── pom.xml
├── .gitignore
├── README.md
├── HUONG_DAN_TEST.md                                # Kịch bản test chi tiết 1-1 & đa phòng
├── docs/                                            # Thư mục chứa ảnh chụp giao diện cho README
└── src/
    ├── main/
    │   ├── java/com/supportchat/
    │   │   ├── RealtimeSupportChatApplication.java  # Entry point Spring Boot
    │   │   ├── config/
    │   │   │   ├── WebSocketConfig.java             # Endpoint /ws + SockJS, broker /topic, /queue, prefix /app
    │   │   │   └── WebSocketEventListener.java      # Bắt SessionDisconnectEvent -> gửi LEAVE & đặt CLOSED
    │   │   ├── controller/
    │   │   │   ├── PageController.java              # Điều hướng /, /customer, /support, /admin
    │   │   │   ├── ChatController.java              # @MessageMapping (/topic/room & /topic/support/rooms)
    │   │   │   └── ChatRestController.java          # REST API đồng bộ (/api/rooms, /messages, /read)
    │   │   ├── service/
    │   │   │   └── ChatRoomService.java             # Quản lý phòng & lịch sử in-memory (ConcurrentHashMap)
    │   │   └── model/
    │   │       ├── MessageType.java                 # Enum: CHAT, JOIN, LEAVE
    │   │       ├── SenderRole.java                  # Enum: CUSTOMER, SUPPORT
    │   │       ├── RoomStatus.java                  # Enum: WAITING, ACTIVE, CLOSED
    │   │       ├── ChatMessage.java                 # Model tin nhắn STOMP
    │   │       ├── ChatRoom.java                    # Metadata & trạng thái 1 phòng chat
    │   │       └── RoomSummary.java                 # DTO broadcast lên /topic/support/rooms
    │   └── resources/
    │       ├── application.properties
    │       ├── static/
    │       │   ├── css/chat.css                     # Giao diện YUMORSKY (4 màu thương hiệu, responsive)
    │       │   ├── images/hero-airplane.png         # Ảnh bìa máy bay (tùy chọn đặt vào đây)
    │       │   └── js/
    │       │       ├── customer-chat.js             # SockJS/STOMP phía Khách hàng (UUID + sessionStorage)
    │       │       └── support-chat.js              # Đa phòng & đồng bộ REST/WS phía Nhân viên
    │       └── templates/
    │           ├── index.html                       # Trang chủ Split-screen 50/50 (/)
    │           ├── customer.html                    # Màn hình nhập tên & widget chat (/customer)
    │           └── support.html                     # Trung tâm Hỗ trợ Bay 100vh 2 cột (/support, /admin)
    └── test/java/com/supportchat/
        └── RealtimeSupportChatApplicationTests.java # Kiểm thử tự động (7/7 tests)
```

---

## 3. Cơ chế hoạt động của WebSocket

### HTTP truyền thống vs WebSocket

| Tiêu chí | HTTP (Request-Response) | WebSocket (Full-duplex) |
|---|---|---|
| Chiều giao tiếp | 1 chiều — Client gửi request, Server trả response. | 2 chiều đồng thời — cả hai chủ động đẩy dữ liệu. |
| Kết nối | Stateless, mở/đóng theo từng request. | 1 kết nối TCP bền vững cho cả phiên. |
| Độ trễ | Cao khi phải *polling* liên tục. | Rất thấp, truyền frame nhẹ theo thời gian thực. |

### Quy trình Handshake & vai trò STOMP / SockJS
1. **HTTP Upgrade Handshake:** Client gửi `GET /ws` kèm header `Upgrade: websocket` và `Connection: Upgrade` → Server xác nhận trả về `101 Switching Protocols`, nâng cấp kết nối lên `ws://` (hoặc `wss://`).
2. **STOMP (Publish / Subscribe):** Định tuyến frame rõ ràng trên nền WebSocket:
   - Prefix `/app`: client gửi lên `@MessageMapping` trên server (ví dụ: `/app/chat.sendMessage/{roomId}`).
   - Prefix `/topic` (1-nhiều) và `/queue` (1-1): server broadcast/gửi về client qua Simple Message Broker.
3. **SockJS:** Kích hoạt qua `.withSockJS()` — ưu tiên WebSocket thuần, tự động *fallback* sang HTTP Streaming / Long Polling nếu trình duyệt hoặc proxy chặn `ws://`.

---

## 4. Sơ đồ luồng dữ liệu

```mermaid
sequenceDiagram
    actor C as Khách hàng (/customer)
    participant S as Spring Boot Server<br/>(ChatController)
    participant R as ChatRoomService<br/>(ConcurrentHashMap)
    participant B as Message Broker<br/>(/topic, /queue)
    actor A as Nhân viên (/support)

    Note over C,A: Bước 1: Kết nối & Đăng ký kênh
    C->>S: SockJS Handshake (/ws) -> Upgrade ws://
    C->>B: SUBSCRIBE /topic/room/{roomId}
    A->>S: GET /api/rooms (đồng bộ khách vào trước)
    A->>S: SockJS Handshake (/ws) -> Upgrade ws://
    A->>B: SUBSCRIBE /topic/support/rooms

    Note over C,A: Bước 2: Khách hàng vào phòng (JOIN)
    C->>S: SEND /app/chat.addUser/{roomId} (role=CUSTOMER, type=JOIN)
    S->>R: Tạo phòng status=WAITING & lưu sessionAttributes
    S->>B: Broadcast JOIN -> /topic/room/{roomId}
    S->>B: Broadcast NEW_ROOM -> /topic/support/rooms
    B-->>A: Cập nhật khách hàng mới (badge "Đang chờ") ở cột trái

    Note over C,A: Bước 3: Gửi tin nhắn thời gian thực
    A->>S: Click chọn phòng -> GET /messages + POST /read (WAITING -> ACTIVE)
    A->>B: SUBSCRIBE /topic/room/{roomId}
    C->>S: SEND /app/chat.sendMessage/{roomId} (content, role=CUSTOMER)
    S->>R: Lưu roomMessages[roomId] & tăng unreadCount
    S->>B: Broadcast tin nhắn -> /topic/room/{roomId}
    S->>B: Broadcast NEW_MESSAGE -> /topic/support/rooms
    B-->>C: Hiển thị tin nhắn bên phải (Night Bordeaux)
    B-->>A: Hiển thị tin nhắn bên trái / badge đỏ chưa đọc

    Note over C,A: Bước 4: Khách hàng đóng tab (LEAVE)
    C--xS: SessionDisconnectEvent
    S->>R: Cập nhật status=CLOSED & lưu tin LEAVE
    S->>B: Broadcast LEAVE -> /topic/room/{roomId}
    S->>B: Broadcast USER_LEFT -> /topic/support/rooms
    B-->>A: Chuyển badge sang "Đã rời" (xám)
```

- `/topic/room/{roomId}`: kênh chat riêng 1-1 giữa đúng hành khách đó và nhân viên đang mở phòng.
- `/topic/support/rooms`: kênh chung cập nhật danh sách phòng (`WAITING` / `ACTIVE` / `CLOSED`), tin nhắn gần nhất, thời gian và badge số tin chưa đọc.

---

## 5. Hướng dẫn chạy & test nhanh

### Khởi chạy
```bash
mvn spring-boot:run
```
*(Chạy kiểm thử tự động: `mvn test`)*

### Các URL chính
- **Trang chủ:** [http://localhost:8080/](http://localhost:8080/)
- **Khách hàng:** [http://localhost:8080/customer](http://localhost:8080/customer)
- **Nhân viên hỗ trợ:** [http://localhost:8080/support](http://localhost:8080/support) (hoặc `/admin`)

### Test nhanh đa phòng (3 tab)
1. Mở **Tab 1 (`/customer`)** nhập `Khách A` và gửi 1 tin nhắn.
2. Mở **Tab 2 (`/customer`)** nhập `Khách B` và gửi 2 tin nhắn (mỗi tab tự sinh `roomId` riêng bằng UUID + `sessionStorage`).
3. Mở **Tab 3 (`/support`)** sau cùng: thấy ngay đủ cả **Khách A** (badge `1`) và **Khách B** (badge `2`, nằm trên). Chuyển qua lại giữa 2 phòng vẫn giữ đủ lịch sử và cập nhật trạng thái `Đang chờ` → `Đang hỗ trợ` → `Đã rời` khi đóng tab khách.

Xem hướng dẫn chi tiết từng bước tại [HUONG_DAN_TEST.md](HUONG_DAN_TEST.md).

---

## 6. Hình ảnh giao diện ứng dụng

![Trang chủ / Đăng nhập YUMORSKY]
<img width="1917" height="1037" alt="image" src="https://github.com/user-attachments/assets/4f432573-35b3-4b0d-9580-6f5222e336b0" />


![Giao diện Khách hàng YUMORSKY]
<img width="1917" height="1040" alt="image" src="https://github.com/user-attachments/assets/c5649176-0b66-4662-afee-d57a7e95d4ee" />


![Giao diện Nhân viên hỗ trợ YUMORSKY]
<img width="1917" height="1037" alt="image" src="https://github.com/user-attachments/assets/e5c84727-41f8-400a-b5f2-6f5693c2c669" />

