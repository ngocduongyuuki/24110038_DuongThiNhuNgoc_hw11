# Hướng dẫn chạy & kiểm thử chức năng Chat Real-time

> **Đề tài:** Chat hỗ trợ khách hàng thời gian thực (Spring Boot + WebSocket STOMP & SockJS)  
> **Sinh viên thực hiện:** Dương Thị Như Ngọc (MSSV: 24110038)

---

## 1. Khởi chạy ứng dụng

1. Mở PowerShell / Terminal tại thư mục gốc của dự án:
   ```powershell
   cd d:\LapTrinhWeb\24110038_DuongThiNhuNgoc_hw11
   ```
2. Chạy ứng dụng Spring Boot bằng Maven:
   ```powershell
   mvn spring-boot:run
   ```
3. Đợi console hiển thị dòng log:
   ```text
   Started RealtimeSupportChatApplication in ... seconds
   ```
4. Mở trình duyệt và truy cập trang chủ điều hướng nhanh:  
   **`http://localhost:8080/`**  
   Tại đây có sẵn 2 nút rõ ràng:
   - **Vào với tư cách Khách hàng** → `/customer` (kèm nút **Mở ở tab mới**)
   - **Vào trang Nhân viên hỗ trợ** → `/support` (kèm nút **Mở ở tab mới**)

---

## 2. Kịch bản 1: Test chat 1-1 giữa Khách hàng và Nhân viên (2 tab)

1. Từ trang chủ `http://localhost:8080/`, mở **2 tab trình duyệt khác nhau**:
   - **Tab 1:** `http://localhost:8080/support` (Nhân viên hỗ trợ)
   - **Tab 2:** `http://localhost:8080/customer` (Khách hàng)
2. Kiểm tra **Tab 1 (`/support`)**:
   - Góc trên bên phải hiển thị trạng thái **Trực tuyến (Real-time)** (chấm xanh lá).
   - Khi chưa chọn khách hàng nào, khung bên phải hiển thị rõ trạng thái **"Chưa chọn khách hàng"** và thông báo **"Hãy chọn một khách hàng ở danh sách bên trái để bắt đầu hỗ trợ"**.
3. Trên **Tab 2 (`/customer`)**:
   - Nhập tên (ví dụ: `Lan Anh`) hoặc nhấn nút mũi tên ngẫu nhiên.
   - Có thể chọn một chủ đề hỗ trợ (tùy chọn), sau đó bấm **Bắt đầu phiên chat hỗ trợ**.
   - Gửi thêm 1–2 tin nhắn (ví dụ: *"Xin chào, mình cần hỏi về đơn hàng #123"*).
4. Quay lại **Tab 1 (`/support`)**:
   - **Kỳ vọng:** Tên **Lan Anh** tự động xuất hiện ở danh sách cột trái với chấm xanh **Online**, thông báo toast góc dưới phải và **badge đỏ** hiển thị số tin nhắn chưa đọc (hoặc badge **"Mới"** nếu khách chưa gửi tin).
   - Nhấn vào **Lan Anh**:
     - Badge chưa đọc / badge "Mới" lập tức biến mất.
     - Toàn bộ lịch sử tin nhắn cũ của phòng được tải đầy đủ lên khung chat bên phải.
     - Gửi câu trả lời (hoặc bấm nút gợi ý trả lời nhanh ở phía trên ô nhập).
5. Kiểm tra **Tab 2 (`/customer`)**:
   - **Kỳ vọng:** Tin nhắn từ nhân viên xuất hiện **tức thời** bên trái (màu trắng/xám), còn tin của khách nằm bên phải (màu xanh dương), có hiển thị thời gian gửi và thông báo hệ thống khi nhân viên tham gia hỗ trợ.

---

## 3. Kịch bản 2: Test Khách A & Khách B vào TRƯỚC, Nhân viên vào SAU (Đa phòng & giữ lịch sử)

Kịch bản này kiểm chứng REST API đồng bộ (`GET /api/rooms`, `GET /api/rooms/{roomId}/messages`, `POST /api/rooms/{roomId}/read`) và 2 kênh WebSocket tách biệt (`/topic/support/rooms` & `/topic/room/{roomId}`):

1. Đảm bảo server đang chạy (`mvn spring-boot:run`), **chưa mở** trang `/support`.
2. **Tab 1 (`/customer` - Khách A):** Nhập tên `Khách A`, bấm **Bắt đầu phiên chat hỗ trợ** và gửi 1 tin nhắn (ví dụ: *"Xin chào, tôi là Khách A"*).
   - Lưu ý: mỗi tab tự sinh `roomId` duy nhất bằng UUID + `sessionStorage` nên Tab 1 và Tab 2 là 2 khách hoàn toàn độc lập.
3. **Tab 2 (`/customer` - Khách B):** Nhập tên `Khách B`, bấm **Bắt đầu phiên chat hỗ trợ** và gửi 2 tin nhắn liên tiếp (ví dụ: *"Chào shop"*, *"Mình là Khách B cần tư vấn"*).
4. **Tab 3 (`/support` - Nhân viên hỗ trợ):** Bây giờ mới mở `http://localhost:8080/support`:
   - **Kỳ vọng ngay khi mở trang:** Nhờ gọi `GET /api/rooms`, danh sách bên trái **vẫn hiển thị đầy đủ cả Khách A và Khách B** (Khách B nằm trên do `lastUpdated` mới hơn).
   - Cả 2 phòng có badge vàng **`Đang chờ`**, kèm badge đỏ số tin chưa đọc (**Khách A: `1`**, **Khách B: `2`**).
5. Bấm chọn **Khách A**:
   - Badge đỏ của Khách A biến mất (`POST /api/rooms/{roomId}/read`), badge trạng thái chuyển từ vàng **`Đang chờ`** sang xanh lá **`Đang hỗ trợ`**.
   - Khung chat nạp đầy đủ tin *"Xin chào, tôi là Khách A"*.
   - Gửi trả lời cho Khách A → chỉ **Tab 1** nhận được, **Tab 2 (Khách B)** không bị trộn tin.
6. Bấm chuyển sang **Khách B**:
   - Badge đỏ `2` của Khách B biến mất, badge trạng thái chuyển sang **`Đang hỗ trợ`**.
   - Khung chat hiển thị đầy đủ cả 2 tin nhắn của Khách B, không lẫn tin của Khách A.
   - Trong lúc đang xem Khách B, thử quay lại **Tab 1 (Khách A)** gửi thêm 1 tin nhắn → quay về Tab 3 thấy Khách A **tự đẩy lên đầu danh sách** kèm **badge đỏ số `1`**.
   - Bấm quay lại **Khách A** → toàn bộ lịch sử trò chuyện cũ và tin mới của Khách A đều còn nguyên đầy đủ.

---

## 4. Kịch bản 3: Test sự kiện rời phòng (`SessionDisconnectEvent` / `LEAVE`)

Có 2 cách để kiểm tra:

- **Cách 1 (Đóng tab trình duyệt đột ngột):**
  1. Đóng **Tab 1** (Khách A) hoặc **Tab 2** (Khách B).
  2. Quan sát **Tab 3 (`/support`)**:
     - Spring Boot phát sự kiện `SessionDisconnectEvent` → `WebSocketEventListener` tự động cập nhật trạng thái phòng thành `CLOSED` và gửi thông báo `LEAVE` vào `/topic/room/{roomId}` + cập nhật lên `/topic/support/rooms`.
     - Trong khung chat xuất hiện dòng thông báo hệ thống: `... đã rời khỏi cuộc trò chuyện.`
     - Badge trạng thái ở cột trái và header chuyển sang màu xám **`Đã rời`**; bộ đếm số phòng đang mở giảm xuống.

- **Cách 2 (Bấm nút Kết thúc):**
  1. Trên tab `/customer`, nhấn nút **Kết thúc** ở góc trên bên phải khung chat.
  2. Tab `/customer` xóa `roomId` trong `sessionStorage` và quay về form nhập tên; bên `/support` nhận thông báo `LEAVE` và chuyển badge sang **`Đã rời`**.

---

## 5. Xử lý nhanh sự cố thường gặp

| Hiện tượng | Cách khắc phục |
|---|---|
| Lỗi `Port 8080 was already in use` | Tắt process Java cũ đang chạy ở cổng 8080, hoặc chạy tạm cổng khác: `mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=8081"`. |
| Không thấy giao diện Bootstrap / không kết nối STOMP | Kiểm tra máy có kết nối Internet để tải CDN (`bootstrap`, `sockjs-client`, `stompjs`). |
| Muốn kiểm tra gói tin WebSocket thực tế | Mở Chrome DevTools (`F12`) → tab **Network** → lọc **WS** → chọn kết nối `websocket` → tab **Messages** để xem từng frame `SUBSCRIBE`, `SEND`, `MESSAGE` của giao thức STOMP. |
| Mất lịch sử tin nhắn sau khi restart server | Đây là hành vi đúng thiết kế vì dự án lưu tạm dữ liệu trong RAM (`ChatRoomService` dùng `ConcurrentHashMap`), không dùng Database. |
