/**
 * Client JavaScript cho giao diện Nhân viên Hỗ trợ (/support hoặc /admin).
 *
 * Luồng hoạt động:
 * 1. Nạp danh sách phòng hiện có từ REST API GET /api/rooms (phòng trường hợp mở tab sau khách hàng).
 * 2. Kết nối WebSocket tới /ws qua SockJS + Stomp.js.
 * 3. Subscribe kênh "/topic/support/notifications" để nhận thông báo real-time khi:
 *    - Có khách hàng mới kết nối (NEW_ROOM)
 *    - Có tin nhắn mới (NEW_MESSAGE -> hiển thị badge đỏ chưa đọc)
 *    - Khách hàng rời phòng (USER_LEFT -> chuyển chấm xanh thành xám)
 * 4. Khi nhân viên click vào 1 phòng:
 *    - Hủy subscribe phòng cũ (nếu có).
 *    - Tải lịch sử tin nhắn từ GET /api/rooms/{roomId}/messages.
 *    - Đánh dấu đã đọc qua POST /api/rooms/{roomId}/read.
 *    - Subscribe "/topic/room/{roomId}" để trao đổi trực tiếp 2 chiều với khách.
 *    - Gửi thông báo JOIN (1 lần duy nhất cho phòng đó) để khách biết nhân viên đã vào.
 */
(function () {
    'use strict';

    // DOM Elements
    const agentNameInput = document.getElementById('agentNameInput');
    const connectionStatus = document.getElementById('supportConnectionStatus');
    const onlineCountBadge = document.getElementById('onlineCountBadge');
    const roomSearchInput = document.getElementById('roomSearchInput');
    const roomListEl = document.getElementById('roomList');

    const emptyChatState = document.getElementById('emptyChatState');
    const activeChatPanel = document.getElementById('activeChatPanel');
    const activeCustomerAvatar = document.getElementById('activeCustomerAvatar');
    const activePresenceDot = document.getElementById('activePresenceDot');
    const activeCustomerName = document.getElementById('activeCustomerName');
    const activeRoomIdBadge = document.getElementById('activeRoomIdBadge');
    const activeCustomerStatus = document.getElementById('activeCustomerStatus');

    const supportMessages = document.getElementById('supportMessages');
    const supportMessageForm = document.getElementById('supportMessageForm');
    const supportMessageInput = document.getElementById('supportMessageInput');
    const quickReplyButtons = document.querySelectorAll('.quick-reply-btn');

    // Trạng thái ứng dụng
    let stompClient = null;
    let currentRoomId = null;
    let currentRoomSubscription = null;
    const roomsMap = new Map();       // roomId -> RoomSummary
    const joinedRooms = new Set();    // Ghi nhớ các phòng nhân viên đã gửi thông báo JOIN

    function getAgentName() {
        const value = agentNameInput.value.trim();
        return value || 'Nhân viên Hỗ trợ';
    }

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

    function getInitial(name) {
        if (!name || !name.trim()) {
            return 'K';
        }
        return name.trim().charAt(0).toUpperCase();
    }

    /** Nạp danh sách phòng đã có từ bộ nhớ server */
    function loadInitialRooms() {
        fetch('/api/rooms')
            .then(res => res.ok ? res.json() : [])
            .then(rooms => {
                rooms.forEach(room => roomsMap.set(room.roomId, room));
                renderRoomList();
            })
            .catch(err => console.error('Không thể tải danh sách phòng:', err));
    }

    /** Sắp xếp và vẽ lại cột danh sách khách hàng bên trái */
    function renderRoomList() {
        const keyword = roomSearchInput.value.trim().toLowerCase();
        const allRooms = Array.from(roomsMap.values());

        // Đếm tổng số khách đang Online
        const onlineCount = allRooms.filter(r => r.online).length;
        onlineCountBadge.textContent = `${onlineCount} Online`;

        // Lọc theo từ khóa tìm kiếm & sắp xếp Online trước, hoạt động mới nhất lên trên
        const filtered = allRooms
            .filter(r => {
                if (!keyword) return true;
                return (r.customerName || '').toLowerCase().includes(keyword)
                    || (r.roomId || '').toLowerCase().includes(keyword);
            })
            .sort((a, b) => {
                if (a.online !== b.online) return a.online ? -1 : 1;
                return (b.lastActivityEpoch || 0) - (a.lastActivityEpoch || 0);
            });

        roomListEl.innerHTML = '';

        if (filtered.length === 0) {
            const empty = document.createElement('div');
            empty.className = 'text-center text-muted small py-5 px-3';
            const icon = document.createElement('i');
            icon.className = 'bi bi-inbox fs-2 d-block mb-2 text-primary opacity-50';
            const text = document.createElement('div');
            text.textContent = keyword
                ? 'Không tìm thấy khách hàng phù hợp.'
                : 'Chưa có khách hàng nào kết nối. Hãy mở tab /customer để bắt đầu.';
            empty.appendChild(icon);
            empty.appendChild(text);
            roomListEl.appendChild(empty);
            return;
        }

        filtered.forEach(room => {
            const item = document.createElement('div');
            item.className = 'room-item' + (room.roomId === currentRoomId ? ' active' : '');
            item.addEventListener('click', () => selectRoom(room.roomId));

            // Avatar + chấm Online/Offline
            const avatarWrap = document.createElement('div');
            avatarWrap.className = 'room-avatar-wrap';
            const avatar = document.createElement('div');
            avatar.className = 'avatar-circle';
            avatar.textContent = getInitial(room.customerName);
            const dot = document.createElement('span');
            dot.className = 'presence-dot' + (room.online ? ' online' : '');
            avatarWrap.appendChild(avatar);
            avatarWrap.appendChild(dot);

            // Nội dung tóm tắt phòng
            const info = document.createElement('div');
            info.className = 'flex-grow-1 min-w-0';

            const topRow = document.createElement('div');
            topRow.className = 'd-flex align-items-center justify-content-between gap-2';
            const nameEl = document.createElement('span');
            nameEl.className = 'fw-semibold text-truncate';
            nameEl.textContent = room.customerName || 'Khách hàng';
            const timeEl = document.createElement('span');
            timeEl.className = 'text-muted flex-shrink-0';
            timeEl.style.fontSize = '0.72rem';
            timeEl.textContent = room.lastActivityTime || '';
            topRow.appendChild(nameEl);
            topRow.appendChild(timeEl);

            const bottomRow = document.createElement('div');
            bottomRow.className = 'd-flex align-items-center justify-content-between gap-2 mt-1';
            const previewEl = document.createElement('div');
            previewEl.className = 'room-preview flex-grow-1';
            previewEl.textContent = room.lastMessage || room.roomId;
            bottomRow.appendChild(previewEl);

            // Badge số tin nhắn chưa đọc (chỉ hiện khi unreadCount > 0)
            if (room.unreadCount > 0 && room.roomId !== currentRoomId) {
                const badge = document.createElement('span');
                badge.className = 'unread-badge flex-shrink-0';
                badge.textContent = room.unreadCount > 99 ? '99+' : String(room.unreadCount);
                bottomRow.appendChild(badge);
            }

            info.appendChild(topRow);
            info.appendChild(bottomRow);

            const subMeta = document.createElement('div');
            subMeta.className = 'text-muted mt-1';
            subMeta.style.fontSize = '0.7rem';
            subMeta.textContent = `${room.roomId} • ${room.online ? 'Đang online' : 'Đã offline'}`;
            info.appendChild(subMeta);

            item.appendChild(avatarWrap);
            item.appendChild(info);
            roomListEl.appendChild(item);
        });
    }

    /** Cập nhật header khung chat bên phải theo thông tin phòng hiện tại */
    function updateActiveHeader(room) {
        if (!room) return;
        activeCustomerAvatar.textContent = getInitial(room.customerName);
        activeCustomerName.textContent = room.customerName || 'Khách hàng';
        activeRoomIdBadge.textContent = room.roomId;
        if (room.online) {
            activePresenceDot.classList.add('online');
            activeCustomerStatus.textContent = 'Đang online • Sẵn sàng trao đổi';
        } else {
            activePresenceDot.classList.remove('online');
            activeCustomerStatus.textContent = 'Đã ngắt kết nối (offline)';
        }
    }

    /** Render tin nhắn vào khung chat bên phải (an toàn XSS bằng textContent) */
    function appendMessage(message) {
        if (message.type === 'JOIN' || message.type === 'LEAVE') {
            const sysEl = document.createElement('div');
            sysEl.className = 'message-system' + (message.type === 'LEAVE' ? ' leave' : '');
            const timePart = message.timestamp ? `[${message.timestamp}] ` : '';
            sysEl.textContent = timePart + (message.content || '');
            supportMessages.appendChild(sysEl);
        } else {
            const isSelf = message.role === 'SUPPORT';
            const row = document.createElement('div');
            row.className = 'message-row ' + (isSelf ? 'self' : 'other');

            const meta = document.createElement('div');
            meta.className = 'message-meta';
            const label = isSelf
                ? `${message.sender || getAgentName()} (Bạn)`
                : (message.sender || 'Khách hàng');
            meta.textContent = message.timestamp ? `${label} • ${message.timestamp}` : label;

            const bubble = document.createElement('div');
            bubble.className = 'message-bubble';
            bubble.textContent = message.content || '';

            row.appendChild(meta);
            row.appendChild(bubble);
            supportMessages.appendChild(row);
        }
        supportMessages.scrollTop = supportMessages.scrollHeight;
    }

    /** Gọi API đánh dấu phòng đã đọc để xóa badge đỏ */
    function markRoomRead(roomId) {
        fetch(`/api/rooms/${encodeURIComponent(roomId)}/read`, { method: 'POST' })
            .catch(() => { /* Bỏ qua lỗi mạng nhẹ */ });
    }

    /** Chọn một phòng khách hàng để xem lịch sử và chat trực tiếp */
    function selectRoom(roomId) {
        if (!roomId || !roomsMap.has(roomId)) return;

        // Hủy lắng nghe phòng cũ để tránh hiển thị lẫn tin nhắn
        if (currentRoomSubscription) {
            currentRoomSubscription.unsubscribe();
            currentRoomSubscription = null;
        }

        currentRoomId = roomId;
        const room = roomsMap.get(roomId);
        room.unreadCount = 0;

        // Hiển thị panel chat bên phải
        emptyChatState.classList.add('d-none');
        activeChatPanel.classList.remove('d-none');
        activeChatPanel.classList.add('d-flex');
        updateActiveHeader(room);
        renderRoomList();

        // 1. Nạp lịch sử tin nhắn đã có của phòng
        supportMessages.innerHTML = '';
        fetch(`/api/rooms/${encodeURIComponent(roomId)}/messages`)
            .then(res => res.ok ? res.json() : [])
            .then(history => {
                // Đảm bảo nhân viên vẫn đang chọn đúng phòng này
                if (currentRoomId !== roomId) return;

                supportMessages.innerHTML = '';
                history.forEach(appendMessage);

                // 2. Sau khi render xong lịch sử mới subscribe kênh real-time của phòng
                if (stompClient && stompClient.connected) {
                    currentRoomSubscription = stompClient.subscribe('/topic/room/' + roomId, function (payload) {
                        const msg = JSON.parse(payload.body);
                        appendMessage(msg);
                    });

                    // 3. Nếu nhân viên chưa gửi JOIN vào phòng này lần nào thì gửi thông báo cho khách biết
                    if (!joinedRooms.has(roomId)) {
                        joinedRooms.add(roomId);
                        const agent = getAgentName();
                        stompClient.send('/app/chat.addUser/' + roomId, {}, JSON.stringify({
                            sender: agent,
                            role: 'SUPPORT',
                            type: 'JOIN',
                            roomId: roomId,
                            content: `${agent} đã tham gia hỗ trợ bạn.`
                        }));
                    }
                }

                // 4. Reset badge chưa đọc trên server
                markRoomRead(roomId);
                supportMessageInput.focus();
            })
            .catch(err => console.error('Lỗi tải lịch sử tin nhắn:', err));
    }

    /** Kết nối WebSocket STOMP qua SockJS */
    function connect() {
        setConnectionStatus('connecting', 'Đang kết nối...');
        const socket = new SockJS('/ws');
        stompClient = Stomp.over(socket);
        stompClient.debug = null;

        stompClient.connect({}, function () {
            setConnectionStatus('connected', 'Trực tuyến (Real-time)');

            // Subscribe kênh thông báo tổng hợp cho mọi nhân viên hỗ trợ
            stompClient.subscribe('/topic/support/notifications', function (payload) {
                const summary = JSON.parse(payload.body);
                if (!summary || !summary.roomId) return;

                // Nếu đây là phòng nhân viên đang mở và có tin nhắn mới từ khách -> tự đánh dấu đã đọc
                if (summary.roomId === currentRoomId) {
                    if (summary.unreadCount > 0 && summary.eventType === 'NEW_MESSAGE') {
                        summary.unreadCount = 0;
                        markRoomRead(currentRoomId);
                    }
                    roomsMap.set(summary.roomId, summary);
                    updateActiveHeader(summary);
                } else {
                    roomsMap.set(summary.roomId, summary);
                }

                renderRoomList();
            });
        }, function () {
            setConnectionStatus('disconnected', 'Mất kết nối');
        });
    }

    /** Gửi tin nhắn trả lời của nhân viên hỗ trợ vào phòng đang chọn */
    function sendReply(content) {
        if (!currentRoomId || !stompClient || !stompClient.connected) return;
        const trimmed = content.trim();
        if (!trimmed) return;

        stompClient.send('/app/chat.sendMessage/' + currentRoomId, {}, JSON.stringify({
            sender: getAgentName(),
            content: trimmed,
            type: 'CHAT',
            role: 'SUPPORT',
            roomId: currentRoomId
        }));
    }

    // ===== Gắn sự kiện UI =====
    supportMessageForm.addEventListener('submit', function (event) {
        event.preventDefault();
        sendReply(supportMessageInput.value);
        supportMessageInput.value = '';
        supportMessageInput.focus();
    });

    roomSearchInput.addEventListener('input', renderRoomList);

    quickReplyButtons.forEach(btn => {
        btn.addEventListener('click', function () {
            const replyText = btn.getAttribute('data-reply') || '';
            supportMessageInput.value = replyText;
            supportMessageInput.focus();
        });
    });

    window.addEventListener('beforeunload', function () {
        if (stompClient && stompClient.connected) {
            stompClient.disconnect();
        }
    });

    // Khởi tạo khi mở trang
    loadInitialRooms();
    connect();
})();
