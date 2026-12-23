/**
 * Client JavaScript cho giao diện Khách hàng (/customer).
 * Sử dụng SockJS + Stomp.js để kết nối tới endpoint /ws của Spring Boot.
 *
 * Luồng hoạt động:
 * 1. Khách hàng nhập tên (hoặc tạo ngẫu nhiên) -> sinh mã phòng duy nhất (ROOM-XXXX).
 * 2. Mở kết nối SockJS tới "/ws" và bọc bằng giao thức STOMP.
 * 3. Subscribe kênh phòng riêng "/topic/room/{roomId}" để nhận tin real-time.
 * 4. Gửi frame JOIN tới "/app/chat.addUser/{roomId}" để báo danh và thông báo cho Nhân viên.
 * 5. Khi gõ tin -> gửi frame CHAT tới "/app/chat.sendMessage/{roomId}".
 */
(function () {
    'use strict';

    // DOM Elements
    const joinSection = document.getElementById('joinSection');
    const chatSection = document.getElementById('chatSection');
    const joinForm = document.getElementById('joinForm');
    const customerNameInput = document.getElementById('customerNameInput');
    const randomNameBtn = document.getElementById('randomNameBtn');
    const topicSelect = document.getElementById('topicSelect');
    const joinError = document.getElementById('joinError');
    const startChatBtn = document.getElementById('startChatBtn');

    const connectionStatus = document.getElementById('connectionStatus');
    const roomCodeBadge = document.getElementById('roomCodeBadge');
    const displayCustomerName = document.getElementById('displayCustomerName');
    const messagesContainer = document.getElementById('customerMessages');
    const messageForm = document.getElementById('customerMessageForm');
    const messageInput = document.getElementById('customerMessageInput');
    const leaveChatBtn = document.getElementById('leaveChatBtn');

    // Trạng thái phiên chat
    let stompClient = null;
    let currentUser = '';
    let currentRoomId = '';
    let selectedTopic = '';

    const ROOM_STORAGE_KEY = 'support_chat_room_id';

    /** Tạo mã ngắn ngẫu nhiên dùng cho tên khách hàng */
    function generateCode(prefix, length) {
        const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
        let result = '';
        for (let i = 0; i < length; i++) {
            result += chars.charAt(Math.floor(Math.random() * chars.length));
        }
        return `${prefix}-${result}`;
    }

    /**
     * Lấy hoặc sinh roomId duy nhất cho từng tab trình duyệt bằng UUID + sessionStorage.
     * Vì sessionStorage tách biệt theo từng tab nên mở 2 tab /customer khác nhau
     * sẽ tạo ra 2 phòng hoàn toàn độc lập trên danh sách của Nhân viên hỗ trợ.
     */
    function getOrCreateRoomId() {
        let existingId = sessionStorage.getItem(ROOM_STORAGE_KEY);
        if (existingId) {
            return existingId;
        }
        let uniquePart;
        if (window.crypto && typeof window.crypto.randomUUID === 'function') {
            uniquePart = window.crypto.randomUUID().split('-')[0].toUpperCase();
        } else {
            uniquePart = (Date.now().toString(36) + Math.random().toString(36).slice(2, 6)).toUpperCase();
        }
        const newRoomId = `ROOM-${uniquePart}`;
        sessionStorage.setItem(ROOM_STORAGE_KEY, newRoomId);
        return newRoomId;
    }

    function clearRoomId() {
        sessionStorage.removeItem(ROOM_STORAGE_KEY);
    }

    /** Cập nhật badge trạng thái kết nối WebSocket ở thanh navbar */
    function setConnectionStatus(state, text) {
        const dot = connectionStatus.querySelector('.status-dot');
        const label = connectionStatus.querySelector('.status-text');
        dot.classList.remove('connected', 'disconnected');
        if (state === 'connected') {
            dot.classList.add('connected');
        } else if (state === 'disconnected') {
            dot.classList.add('disconnected');
        }
        label.textContent = text;
    }

    /** Hiển thị thông báo lỗi ở form bắt đầu */
    function showJoinError(message) {
        joinError.textContent = message;
        joinError.classList.remove('d-none');
    }

    function hideJoinError() {
        joinError.classList.add('d-none');
        joinError.textContent = '';
    }

    /**
     * Render một tin nhắn vào khung chat (dùng textContent để chống XSS).
     * - JOIN / LEAVE: căn giữa dạng thông báo hệ thống.
     * - CHAT của Khách hàng (role === 'CUSTOMER'): căn phải, màu xanh dương.
     * - CHAT của Nhân viên (role === 'SUPPORT'): căn trái, màu trắng/xám.
     */
    function appendMessage(message) {
        if (message.type === 'JOIN' || message.type === 'LEAVE') {
            const sysEl = document.createElement('div');
            sysEl.className = 'message-system' + (message.type === 'LEAVE' ? ' leave' : '');
            const timePart = message.timestamp ? `[${message.timestamp}] ` : '';
            sysEl.textContent = timePart + (message.content || `${message.sender} đã cập nhật trạng thái.`);
            messagesContainer.appendChild(sysEl);
        } else {
            const isSelf = message.role === 'CUSTOMER';
            const row = document.createElement('div');
            row.className = 'message-row ' + (isSelf ? 'self' : 'other');

            const meta = document.createElement('div');
            meta.className = 'message-meta';
            const roleLabel = isSelf ? 'Bạn' : `${message.sender || 'Nhân viên Hỗ trợ'} (Hỗ trợ)`;
            meta.textContent = message.timestamp ? `${roleLabel} • ${message.timestamp}` : roleLabel;

            const bubble = document.createElement('div');
            bubble.className = 'message-bubble';
            bubble.textContent = message.content || '';

            row.appendChild(meta);
            row.appendChild(bubble);
            messagesContainer.appendChild(row);
        }

        // Tự động cuộn xuống tin nhắn mới nhất
        messagesContainer.scrollTop = messagesContainer.scrollHeight;
    }

    /** Khởi tạo kết nối WebSocket (SockJS + STOMP) */
    function connect() {
        hideJoinError();
        startChatBtn.disabled = true;
        setConnectionStatus('connecting', 'Đang kết nối...');

        // 1. Tạo kết nối SockJS tới endpoint /ws đã cấu hình trong WebSocketConfig.java
        const socket = new SockJS('/ws');
        stompClient = Stomp.over(socket);
        // Tắt log frame STOMP dài dòng trên console (bật lại nếu cần debug)
        stompClient.debug = null;

        // 2. Thực hiện STOMP CONNECT frame
        stompClient.connect({}, onConnected, onError);
    }

    /** Callback khi bắt tay WebSocket + STOMP thành công */
    function onConnected() {
        setConnectionStatus('connected', 'Đã kết nối Real-time');
        startChatBtn.disabled = false;

        // Chuyển giao diện từ form đăng nhập sang khung chat
        joinSection.classList.add('d-none');
        chatSection.classList.remove('d-none');
        roomCodeBadge.textContent = currentRoomId;
        displayCustomerName.textContent = currentUser;
        messagesContainer.innerHTML = '';

        // 3. Đăng ký (subscribe) lắng nghe mọi tin nhắn gửi vào phòng của khách hàng
        stompClient.subscribe('/topic/room/' + currentRoomId, function (payload) {
            const receivedMessage = JSON.parse(payload.body);
            appendMessage(receivedMessage);
        });

        // 4. Gửi thông báo JOIN lên server để lưu session attributes & báo cho nhân viên hỗ trợ
        const joinPayload = {
            sender: currentUser,
            role: 'CUSTOMER',
            type: 'JOIN',
            roomId: currentRoomId,
            content: `${currentUser} đã bắt đầu yêu cầu hỗ trợ.`
        };
        stompClient.send('/app/chat.addUser/' + currentRoomId, {}, JSON.stringify(joinPayload));

        // Nếu khách có chọn chủ đề trước khi vào, tự động gửi tin nhắn mở đầu
        if (selectedTopic) {
            sendChatContent(`Xin chào, tôi cần hỗ trợ về chủ đề: ${selectedTopic}`);
        }

        messageInput.focus();
    }

    /** Callback khi mất kết nối hoặc không kết nối được tới server */
    function onError() {
        setConnectionStatus('disconnected', 'Mất kết nối');
        startChatBtn.disabled = false;
        if (!joinSection.classList.contains('d-none')) {
            showJoinError('Không thể kết nối tới máy chủ WebSocket. Vui lòng kiểm tra server Spring Boot đang chạy!');
        } else {
            appendMessage({
                type: 'LEAVE',
                content: 'Mất kết nối tới máy chủ WebSocket. Vui lòng tải lại trang để kết nối lại.'
            });
        }
    }

    /** Gửi một tin nhắn CHAT lên server qua "/app/chat.sendMessage/{roomId}" */
    function sendChatContent(content) {
        if (!stompClient || !stompClient.connected) {
            return;
        }
        const trimmed = content.trim();
        if (!trimmed) {
            return;
        }

        const chatMessage = {
            sender: currentUser,
            content: trimmed,
            type: 'CHAT',
            role: 'CUSTOMER',
            roomId: currentRoomId
        };
        stompClient.send('/app/chat.sendMessage/' + currentRoomId, {}, JSON.stringify(chatMessage));
    }

    /** Ngắt kết nối khi khách nhấn "Kết thúc" */
    function disconnectAndReset() {
        if (stompClient && stompClient.connected) {
            stompClient.disconnect(function () {
                setConnectionStatus('disconnected', 'Đã ngắt kết nối');
            });
        } else {
            setConnectionStatus('disconnected', 'Chưa kết nối');
        }
        stompClient = null;
        currentRoomId = '';
        clearRoomId();
        chatSection.classList.add('d-none');
        joinSection.classList.remove('d-none');
        messagesContainer.innerHTML = '';
        messageInput.value = '';
    }

    // ===== Gắn sự kiện UI =====
    randomNameBtn.addEventListener('click', function () {
        customerNameInput.value = generateCode('Khách', 4);
        customerNameInput.focus();
    });

    joinForm.addEventListener('submit', function (event) {
        event.preventDefault();
        const name = customerNameInput.value.trim();
        if (!name) {
            showJoinError('Vui lòng nhập tên của bạn hoặc nhấn tạo tên ngẫu nhiên.');
            return;
        }
        currentUser = name;
        selectedTopic = topicSelect.value;
        currentRoomId = getOrCreateRoomId();
        connect();
    });

    messageForm.addEventListener('submit', function (event) {
        event.preventDefault();
        sendChatContent(messageInput.value);
        messageInput.value = '';
        messageInput.focus();
    });

    leaveChatBtn.addEventListener('click', function () {
        disconnectAndReset();
    });

    // Tự động đóng kết nối gọn gàng khi người dùng đóng tab/trình duyệt
    window.addEventListener('beforeunload', function () {
        if (stompClient && stompClient.connected) {
            stompClient.disconnect();
        }
    });
})();
