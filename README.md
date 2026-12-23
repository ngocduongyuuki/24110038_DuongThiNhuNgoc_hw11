# Real-time Customer Support Chat (Spring Boot + WebSocket STOMP & SockJS)

> **Bài tập môn Lập trình Web**  
> **Đề tài:** Xây dựng chức năng Chat hỗ trợ khách hàng thời gian thực (Real-time Customer Support Chat) sử dụng WebSocket (STOMP + SockJS) và Spring Boot.  
> **Sinh viên thực hiện:** Dương Thị Như Ngọc  
> **MSSV:** 24110038

---

## 1. Giới thiệu & Công nghệ sử dụng

Dự án mô phỏng hệ thống chăm sóc khách hàng trực tuyến cho phép nhiều khách hàng cùng mở phiên chat hỗ trợ riêng biệt (phân tách theo `roomId`) và trao đổi tin nhắn **hai chiều theo thời gian thực** với nhân viên hỗ trợ mà không cần tải lại trang.

| Thành phần | Công nghệ / Thư viện |
|---|---|
| Ngôn ngữ & Build | Java 17+, Maven |
| Framework Backend | Spring Boot 3.5.16 (`spring-boot-starter-web`, `spring-boot-starter-websocket`, `spring-boot-starter-thymeleaf`) |
| Giao thức Real-time | WebSocket, STOMP, SockJS |
| Lưu trữ tạm thời | In-Memory (`ConcurrentHashMap` + `CopyOnWriteArrayList`) — chạy ngay không cần cấu hình Database |
| Giao diện Frontend | Thymeleaf, Bootstrap 5.3.3, Bootstrap Icons 1.11.3, CSS hiện đại |
| Thư viện Client JS | `sockjs-client@1.6.1`, `stompjs@2.3.3` (nhúng qua CDN jsDelivr) |

---

## 2. Cấu trúc thư mục (Kiến trúc 3 tầng)

```text
24110038_DuongThiNhuNgoc_hw11/
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/com/supportchat/
    │   │   ├── RealtimeSupportChatApplication.java   # Class khởi chạy ứng dụng
    │   │   ├── config/
    │   │   │   ├── WebSocketConfig.java              # Cấu hình endpoint /ws, SockJS & Broker
    │   │   │   └── WebSocketEventListener.java       # Xử lý SessionDisconnectEvent (tự gửi LEAVE)
    │   │   ├── controller/                           # Tầng Presentation / Controller
    │   │   │   ├── PageController.java               # Điều hướng /, /customer, /support, /admin
    │   │   │   ├── ChatController.java               # WebSocket @MessageMapping (/topic/room & /topic/support/rooms)
    │   │   │   └── ChatRestController.java           # REST API đồng bộ (/api/rooms, /messages, /read)
    │   │   ├── service/                              # Tầng Business Logic + Lưu trữ In-Memory thread-safe
    │   │   │   └── ChatRoomService.java              # ConcurrentHashMap rooms & roomMessages, WAITING/ACTIVE/CLOSED
    │   │   └── model/                                # Các lớp Model & DTO
    │   │       ├── MessageType.java                  # Enum: CHAT, JOIN, LEAVE
    │   │       ├── SenderRole.java                   # Enum: CUSTOMER, SUPPORT
    │   │       ├── RoomStatus.java                   # Enum: WAITING, ACTIVE, CLOSED
    │   │       ├── ChatMessage.java                  # Đối tượng tin nhắn gửi qua STOMP
    │   │       ├── ChatRoom.java                     # Thông tin & trạng thái 1 phòng chat
    │   │       └── RoomSummary.java                  # DTO cập nhật phòng trên /topic/support/rooms
    │   └── resources/
    │       ├── application.properties
    │       ├── static/
    │       │   ├── css/chat.css                      # Giao diện tone xanh dương, responsive
    │       │   └── js/
    │       │       ├── customer-chat.js              # Logic WebSocket phía Khách hàng
    │       │       └── support-chat.js               # Logic WebSocket phía Nhân viên hỗ trợ
    │       └── templates/
    │           ├── customer.html                     # Trang Khách hàng (/, /customer)
    │           └── support.html                      # Trang Nhân viên (/support, /admin)
    └── test/
        └── java/com/supportchat/
            └── RealtimeSupportChatApplicationTests.java  # Kiểm thử tự động
```

---

## 3. Cơ chế hoạt động của WebSocket (Tài liệu ôn tập)

### 3.1. So sánh HTTP thông thường vs WebSocket

| Tiêu chí | HTTP truyền thống (Request-Response) | WebSocket (Full-duplex) |
|---|---|---|
| Chiều giao tiếp | **1 chiều (Half-duplex):** Chỉ Client chủ động gửi request, Server trả response rồi đóng. | **2 chiều đồng thời (Full-duplex):** Cả Client và Server đều có thể chủ động đẩy dữ liệu bất cứ lúc nào. |
| Vòng đời kết nối | Mở mới / đóng lại theo từng request (stateless). | Duy trì **1 kết nối TCP bền vững** cho suốt phiên làm việc. |
| Độ trễ & băng thông | Header HTTP lớn lặp lại nhiều lần; nếu muốn real-time phải dùng *polling* tốn tài nguyên. | Frame dữ liệu rất nhẹ, độ trễ cực thấp (gần như tức thời). |
| Ứng dụng phù hợp | Web tĩnh, REST API CRUD, biểu mẫu. | Chat real-time, thông báo tức thời, game online, bảng giá chứng khoán. |

### 3.2. Quy trình bắt tay (WebSocket Handshake)

Kết nối WebSocket bắt đầu từ một yêu cầu **HTTP thông thường** có header yêu cầu nâng cấp giao thức (`Upgrade`):

1. **Client gửi HTTP Upgrade Request:**
   ```http
   GET /ws HTTP/1.1
   Host: localhost:8080
   Upgrade: websocket
   Connection: Upgrade
   Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==
   Sec-WebSocket-Version: 13
   ```
2. **Server xác nhận và trả về mã `101 Switching Protocols`:**
   ```http
   HTTP/1.1 101 Switching Protocols
   Upgrade: websocket
   Connection: Upgrade
   Sec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo=
   ```
3. Từ thời điểm này, kết nối HTTP được chuyển thành kênh **WebSocket (`ws://` hoặc `wss://` khi có TLS)** hai chiều chạy liên tục trên cùng kết nối TCP đó.

### 3.3. Vai trò của STOMP và SockJS

- **STOMP (Simple Text Oriented Messaging Protocol):**  
  WebSocket thuần chỉ truyền dữ liệu dạng text/binary thô mà không định nghĩa "tin nhắn này gửi cho phòng nào" hay "ai đang lắng nghe". STOMP đóng vai trò giao thức lớp trên cung cấp mô hình **Publish / Subscribe** rõ ràng:
  - Client gửi lên server qua prefix `/app` (ví dụ: `/app/chat.sendMessage/{roomId}`) -> Spring định tuyến vào `@MessageMapping`.
  - Server broadcast/gửi về client qua prefix `/topic` (1-nhiều, ví dụ: `/topic/room/{roomId}`) và `/queue` (hỗ trợ kênh riêng 1-1 qua `/user`).
- **SockJS:**  
  Một số trình duyệt cũ hoặc mạng công ty/tường lửa/proxy có thể chặn kết nối `ws://`. Khi bật `.withSockJS()`, SockJS sẽ ưu tiên dùng WebSocket thuần trước; nếu không khả dụng sẽ tự động *fallback* sang các cơ chế tương thích HTTP (Streaming / Long Polling) để ứng dụng chat vẫn hoạt động mượt mà.

---

## 4. Sơ đồ luồng dữ liệu gửi/nhận tin nhắn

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
    B-->>C: Hiển thị tin nhắn bên phải (màu xanh)
    B-->>A: Hiển thị tin nhắn bên trái / badge đỏ chưa đọc

    Note over C,A: Bước 4: Khách hàng đóng tab (LEAVE)
    C--xS: SessionDisconnectEvent
    S->>R: Cập nhật status=CLOSED & lưu tin LEAVE
    S->>B: Broadcast LEAVE -> /topic/room/{roomId}
    S->>B: Broadcast USER_LEFT -> /topic/support/rooms
    B-->>A: Chuyển badge sang "Đã rời" (xám)
```

**Tóm tắt luồng văn bản:**
1. Khách hàng gõ tin nhắn và nhấn **Gửi** trên giao diện `/customer`.
2. `customer-chat.js` gọi `stompClient.send('/app/chat.sendMessage/{roomId}', ...)`.
3. Do có tiền tố `/app`, Spring chuyển frame tới `@MessageMapping("/chat.sendMessage/{roomId}")` trong `ChatController`.
4. `ChatController` gọi `ChatRoomService` để gán thời gian gửi (`HH:mm:ss`), cập nhật trạng thái phòng (`WAITING` / `ACTIVE` / `CLOSED`), tăng số tin chưa đọc (nếu khách gửi) và lưu vào `ConcurrentHashMap` (`rooms` & `roomMessages`).
5. `SimpMessagingTemplate` đẩy dữ liệu qua 2 kênh tách biệt:
   - `/topic/room/{roomId}` để chỉ đúng Khách hàng đó và Nhân viên đang mở phòng nhận tin.
   - `/topic/support/rooms` để cột trái trang `/support` cập nhật real-time (đẩy khách vừa nhắn lên đầu, hiện badge trạng thái và badge đỏ chưa đọc).

---

## 5. Hướng dẫn cài đặt & chạy dự án

### Yêu cầu môi trường
- Đã cài đặt **JDK 17+** (khuyến nghị JDK 17, 21 hoặc 25).
- Đã cài đặt **Apache Maven 3.8+**.
- Có kết nối Internet để tải thư viện CDN (Bootstrap 5, SockJS, Stomp.js).

### Các bước chạy
1. Mở terminal (PowerShell / Command Prompt) tại thư mục gốc của dự án:
   ```bash
   cd 24110038_DuongThiNhuNgoc_hw11
   ```
2. Chạy ứng dụng bằng lệnh Maven:
   ```bash
   mvn spring-boot:run
   ```
3. Đợi console hiển thị dòng `Started RealtimeSupportChatApplication` (mặc định chạy ở cổng `8080`).

### Các URL kiểm thử
- **Trang chủ điều hướng nhanh:** [http://localhost:8080/](http://localhost:8080/) (chọn nhanh Khách hàng hoặc Nhân viên hỗ trợ)
- **Trang Khách hàng:** [http://localhost:8080/customer](http://localhost:8080/customer)
- **Trang Nhân viên hỗ trợ:** [http://localhost:8080/support](http://localhost:8080/support) (hoặc [http://localhost:8080/admin](http://localhost:8080/admin))

---

## 6. Kịch bản kiểm thử nhanh trên 2 tab trình duyệt

Xem hướng dẫn chi tiết từng bước (chat 1-1, mở 2 khách hàng cùng lúc, kiểm tra sự kiện rời phòng & xử lý sự cố) tại file [HUONG_DAN_TEST.md](HUONG_DAN_TEST.md).

1. Mở **Trang chủ** `http://localhost:8080/`, sau đó mở **Tab 1** (`/support`) và **Tab 2** (`/customer`).
2. Trên **Tab 2 (`/customer`)**: nhập tên (hoặc bấm nút ngẫu nhiên), chọn chủ đề (tùy chọn) rồi nhấn **Bắt đầu phiên chat hỗ trợ**.
3. Quay lại **Tab 1 (`/support`)**: thấy ngay khách hàng mới xuất hiện ở cột trái với chấm xanh **Online** và badge **"Mới"** / **badge đỏ** số tin chưa đọc.
4. Click chọn khách hàng ở cột trái → badge tự động xóa, tải đầy đủ lịch sử tin nhắn cũ → gửi trả lời (hoặc dùng nút gợi ý trả lời nhanh) → tin nhắn hiển thị tức thời bên **Tab 2 (`/customer`)**.
5. Mở thêm **Tab 3 (`/customer`)** với tên khách hàng khác để kiểm chứng hệ thống tách phòng (`roomId`) độc lập và giữ lịch sử khi chuyển qua lại giữa nhiều khách hàng.
6. Đóng **Tab 2** → bên `/support` sẽ tự động nhận thông báo `LEAVE` và chuyển trạng thái khách sang **Offline**.

---

## 7. Hướng dẫn tạo Repository và Push code lên GitHub

Dự án đã kèm sẵn file `.gitignore` chuẩn Java/Maven/IDE (loại trừ `target/`, `.idea/`, `.vscode/`, `*.class`, `*.log`, v.v. để repo sạch sẽ).

1. Đăng nhập GitHub và nhấn **New repository** (ví dụ đặt tên: `24110038-realtime-support-chat-websocket`). Không cần tick khởi tạo `README` hay `.gitignore` vì đã có sẵn.
2. Tại thư mục gốc của dự án, chạy lần lượt các lệnh:
   ```bash
   git init
   git add .
   git commit -m "feat: build real-time customer support chat with Spring Boot WebSocket STOMP and SockJS"
   git branch -M main
   git remote add origin https://github.com/<ten-tai-khoan-github>/24110038-realtime-support-chat-websocket.git
   git push -u origin main
   ```
3. Kiểm tra lại trên GitHub: đảm bảo không có thư mục `target/` và file `README.md` hiển thị đẹp kèm sơ đồ Mermaid.
