/**
 * Client JavaScript cho giao diện Nhân viên Hỗ trợ (/support hoặc /admin).
 * Hỗ trợ 1 nhân viên quản lý đồng thời nhiều khách hàng trên 2 kênh WebSocket tách biệt:
 * - "/topic/support/rooms": kênh chung cập nhật danh sách phòng (status, lastMessage, lastUpdated, unreadCount).
 * - "/topic/room/{roomId}": kênh chat riêng 1-1 cho đúng phòng nhân viên đang mở.
 *
 * Luồng đồng bộ đảm bảo không sót khách vào trước & không mất lịch sử khi chuyển phòng:
 * 1. Vừa mở /support -> gọi GET /api/rooms để hiển thị toàn bộ khách đã kết nối trước đó.
 * 2. Kết nối WebSocket -> subscribe "/topic/support/rooms", sau đó gọi lại GET /api/rooms
 *    một lần nữa để tránh bỏ lỡ khách kết nối đúng thời điểm vừa mở trang.
 * 3. Khi bấm chọn một phòng (currentRoomId):
 *    - Hủy subscribe kênh phòng cũ (nếu có).
 *    - Gọi GET /api/rooms/{roomId}/messages để nạp lại toàn bộ lịch sử tin nhắn.
 *    - Gọi POST /api/rooms/{roomId}/read để reset unreadCount = 0 và xóa badge đỏ.
 *    - Subscribe "/topic/room/{currentRoomId}" (kèm kiểm tra roomId để tuyệt đối không trộn tin).
 *    - Nếu phòng chưa CLOSED và chưa gửi JOIN lần nào -> gửi /app/chat.addUser/{roomId} (role=SUPPORT).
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
    const activeRoomStatusBadge = document.getElementById('activeRoomStatusBadge');
    const activeCustomerStatus = document.getElementById('activeCustomerStatus');

    const supportMessages = document.getElementById('supportMessages');
    const supportMessageForm = document.getElementById('supportMessageForm');
    const supportMessageInput = document.getElementById('supportMessageInput');
    const quickReplyButtons = document.querySelectorAll('.quick-reply-btn');
    const toastContainer = document.getElementById('supportToastContainer');

    // Trạng thái ứng dụng
    let stompClient = null;
    let currentRoomId = null;
    let currentRoomSubscription = null;
    const roomsMap = new Map();       // roomId -> ChatRoom / RoomSummary
    const joinedRooms = new Set();    // Các phòng nhân viên đã gửi thông báo JOIN

    /** Ánh xạ RoomStatus (WAITING / ACTIVE / CLOSED) -> nhãn tiếng Việt & class màu badge */
    function getStatusMeta(status) {
        switch (status) {
            case 'ACTIVE':
                return {
                    label: 'Đang hỗ trợ',
                    badgeClass: 'status-badge-active',
                    online: true,
                    headerText: 'Đang hỗ trợ • Kết nối thời gian thực'
                };
            case 'CLOSED':
                return {
                    label: 'Đã rời',
                    badgeClass: 'status-badge-closed',
                    online: false,
                    headerText: 'Khách hàng đã rời khỏi phòng chat'
                };
            case 'WAITING':
            default:
                return {
                    label: 'Đang chờ',
                    badgeClass: 'status-badge-waiting',
                    online: true,
                    headerText: 'Đang chờ hỗ trợ'
                };
        }
    }

    /** Hiển thị thông báo nổi ngắn gọn (tự ẩn sau 3.5 giây, dùng textContent chống XSS) */
    function showToast(title, detail) {
        if (!toastContainer) return;
        const item = document.createElement('div');
        item.className = 'support-toast-item';

        const icon = document.createElement('i');
        icon.className = 'bi bi-bell-fill text-warning mt-1 flex-shrink-0';

        const body = document.createElement('div');
        const titleEl = document.createElement('div');
        titleEl.className = 'fw-semibold';
        titleEl.textContent = title;
        const detailEl = document.createElement('div');
        detailEl.className = 'opacity-75';
        detailEl.textContent = detail;

        body.appendChild(titleEl);
        body.appendChild(detailEl);
        item.appendChild(icon);
        item.appendChild(body);
        toastContainer.appendChild(item);

        setTimeout(() => {
            item.remove();
        }, 3500);
    }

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

    /** Chuẩn hóa object phòng nhận từ REST API hoặc WebSocket */
    function upsertRoom(roomData) {
        if (!roomData || !roomData.roomId) return;
        const existing = roomsMap.get(roomData.roomId);
        // Nếu đã có dữ liệu mới hơn trong map thì bỏ qua gói tin cũ (phòng race condition REST vs WS)
        if (existing && (roomData.lastUpdatedEpoch || 0) < (existing.lastUpdatedEpoch || 0)
            && roomData.eventType !== 'ROOM_UPDATED') {
            return;
        }
        roomsMap.set(roomData.roomId, {
            roomId: roomData.roomId,
            customerName: roomData.customerName || (existing ? existing.customerName : 'Khách hàng'),
            status: roomData.status || (existing ? existing.status : 'WAITING'),
            lastMessage: roomData.lastMessage !== undefined ? roomData.lastMessage : (existing ? existing.lastMessage : ''),
            lastUpdated: roomData.lastUpdated !== undefined ? roomData.lastUpdated : (existing ? existing.lastUpdated : ''),
            lastUpdatedEpoch: roomData.lastUpdatedEpoch || (existing ? existing.lastUpdatedEpoch : 0),
            unreadCount: roomData.unreadCount !== undefined ? roomData.unreadCount : (existing ? existing.unreadCount : 0)
        });
    }

    /** Gọi GET /api/rooms để đồng bộ toàn bộ khách hàng đã kết nối trước đó */
    function loadInitialRooms() {
        return fetch('/api/rooms')
            .then(res => res.ok ? res.json() : [])
            .then(rooms => {
                rooms.forEach(room => {
                    // Giữ unreadCount = 0 trên UI nếu đang mở đúng phòng đó
                    if (room.roomId === currentRoomId) {
                        room.unreadCount = 0;
                    }
                    upsertRoom(room);
                });
                renderRoomList();
                if (currentRoomId && roomsMap.has(currentRoomId)) {
                    updateActiveHeader(roomsMap.get(currentRoomId));
                }
            })
            .catch(err => console.error('Không thể tải danh sách phòng:', err));
    }

    /** Sắp xếp và vẽ lại cột danh sách khách hàng bên trái */
    function renderRoomList() {
        const keyword = roomSearchInput.value.trim().toLowerCase();
        const allRooms = Array.from(roomsMap.values());

        // Đếm số phòng đang mở (WAITING hoặc ACTIVE)
        const openCount = allRooms.filter(r => r.status !== 'CLOSED').length;
        onlineCountBadge.textContent = `${openCount} Đang mở`;

        // Lọc theo từ khóa và sắp xếp theo lastUpdatedEpoch mới nhất lên đầu
        const filtered = allRooms
            .filter(r => {
                if (!keyword) return true;
                return (r.customerName || '').toLowerCase().includes(keyword)
                    || (r.roomId || '').toLowerCase().includes(keyword);
            })
            .sort((a, b) => (b.lastUpdatedEpoch || 0) - (a.lastUpdatedEpoch || 0));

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
            const statusMeta = getStatusMeta(room.status);
            const item = document.createElement('div');
            item.className = 'room-item' + (room.roomId === currentRoomId ? ' active' : '');
            item.addEventListener('click', () => selectRoom(room.roomId));

            // Avatar + chấm trạng thái Online/Offline
            const avatarWrap = document.createElement('div');
            avatarWrap.className = 'room-avatar-wrap';
            const avatar = document.createElement('div');
            avatar.className = 'avatar-circle';
            avatar.textContent = getInitial(room.customerName);
            const dot = document.createElement('span');
            dot.className = 'presence-dot' + (statusMeta.online ? ' online' : '');
            avatarWrap.appendChild(avatar);
            avatarWrap.appendChild(dot);

            // Cột thông tin phòng
            const info = document.createElement('div');
            info.className = 'flex-grow-1 min-w-0';

            // Dòng 1: Tên khách hàng + thời gian cập nhật gần nhất
            const topRow = document.createElement('div');
            topRow.className = 'd-flex align-items-center justify-content-between gap-2';
            const nameEl = document.createElement('span');
            nameEl.className = 'fw-semibold text-truncate';
            nameEl.textContent = room.customerName || 'Khách hàng';
            const timeEl = document.createElement('span');
            timeEl.className = 'text-muted flex-shrink-0';
            timeEl.style.fontSize = '0.72rem';
            timeEl.textContent = room.lastUpdated || '';
            topRow.appendChild(nameEl);
            topRow.appendChild(timeEl);

            // Dòng 2: Preview 1 dòng tin nhắn gần nhất + badge đỏ chưa đọc
            const bottomRow = document.createElement('div');
            bottomRow.className = 'd-flex align-items-center justify-content-between gap-2 mt-1';
            const previewEl = document.createElement('div');
            previewEl.className = 'room-preview flex-grow-1';
            previewEl.textContent = room.lastMessage || room.roomId;
            bottomRow.appendChild(previewEl);

            if (room.unreadCount > 0 && room.roomId !== currentRoomId) {
                const badge = document.createElement('span');
                badge.className = 'unread-badge flex-shrink-0';
                badge.title = `${room.unreadCount} tin nhắn chưa đọc`;
                badge.textContent = room.unreadCount > 99 ? '99+' : String(room.unreadCount);
                bottomRow.appendChild(badge);
            }

            // Dòng 3: Badge màu trạng thái (Đang chờ / Đang hỗ trợ / Đã rời) + mã phòng
            const statusRow = document.createElement('div');
            statusRow.className = 'd-flex align-items-center justify-content-between gap-2 mt-1';
            const statusBadge = document.createElement('span');
            statusBadge.className = `room-status-badge ${statusMeta.badgeClass}`;
            statusBadge.textContent = statusMeta.label;
            const codeEl = document.createElement('span');
            codeEl.className = 'text-muted text-truncate';
            codeEl.style.fontSize = '0.68rem';
            codeEl.textContent = room.roomId;
            statusRow.appendChild(statusBadge);
            statusRow.appendChild(codeEl);

            info.appendChild(topRow);
            info.appendChild(bottomRow);
            info.appendChild(statusRow);

            item.appendChild(avatarWrap);
            item.appendChild(info);
            roomListEl.appendChild(item);
        });
    }

    /** Cập nhật header khung chat bên phải theo thông tin phòng hiện tại */
    function updateActiveHeader(room) {
        if (!room) return;
        const statusMeta = getStatusMeta(room.status);
        activeCustomerAvatar.textContent = getInitial(room.customerName);
        activeCustomerName.textContent = room.customerName || 'Khách hàng';
        activeRoomIdBadge.textContent = room.roomId;

        if (activeRoomStatusBadge) {
            activeRoomStatusBadge.className = `room-status-badge ${statusMeta.badgeClass}`;
            activeRoomStatusBadge.textContent = statusMeta.label;
        }
        if (statusMeta.online) {
            activePresenceDot.classList.add('online');
        } else {
            activePresenceDot.classList.remove('online');
        }
        activeCustomerStatus.textContent = statusMeta.headerText;
    }

    /** Render tin nhắn vào khung chat bên phải (dùng textContent để chống XSS) */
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

    /** Gọi POST /api/rooms/{roomId}/read để reset badge đỏ chưa đọc trên server */
    function markRoomRead(roomId) {
        fetch(`/api/rooms/${encodeURIComponent(roomId)}/read`, { method: 'POST' })
            .then(res => res.ok ? res.json() : null)
            .then(updated => {
                if (updated && updated.roomId) {
                    upsertRoom(updated);
                    if (updated.roomId === currentRoomId) {
                        updateActiveHeader(roomsMap.get(updated.roomId));
                    }
                    renderRoomList();
                }
            })
            .catch(() => { /* Bỏ qua lỗi mạng nhẹ */ });
    }

    /**
     * Chọn một phòng khách hàng để xem lịch sử và chat trực tiếp 1-1.
     * Hủy subscribe phòng cũ trước khi đăng ký phòng mới để tuyệt đối không trộn tin nhắn.
     */
    function selectRoom(roomId) {
        if (!roomId || !roomsMap.has(roomId)) return;
        if (roomId === currentRoomId) return;

        // 1. Hủy subscribe kênh phòng cũ (nếu có)
        if (currentRoomSubscription) {
            currentRoomSubscription.unsubscribe();
            currentRoomSubscription = null;
        }

        currentRoomId = roomId;
        const room = roomsMap.get(roomId);
        // Cập nhật UI tức thì (xóa badge đỏ, chuyển WAITING -> ACTIVE nếu chưa CLOSED)
        room.unreadCount = 0;
        if (room.status === 'WAITING') {
            room.status = 'ACTIVE';
        }

        emptyChatState.classList.add('d-none');
        activeChatPanel.classList.remove('d-none');
        activeChatPanel.classList.add('d-flex');
        updateActiveHeader(room);
        renderRoomList();

        // 2. Gọi GET /api/rooms/{roomId}/messages để nạp lại toàn bộ lịch sử chat
        supportMessages.innerHTML = '';
        fetch(`/api/rooms/${encodeURIComponent(roomId)}/messages`)
            .then(res => res.ok ? res.json() : [])
            .then(history => {
                // Đảm bảo nhân viên vẫn đang chọn đúng phòng này khi fetch hoàn tất
                if (currentRoomId !== roomId) return;

                supportMessages.innerHTML = '';
                history.forEach(appendMessage);

                // 3. Reset unreadCount = 0 trên server
                markRoomRead(roomId);

                // 4. Subscribe kênh riêng /topic/room/{currentRoomId}
                if (stompClient && stompClient.connected) {
                    currentRoomSubscription = stompClient.subscribe('/topic/room/' + roomId, function (payload) {
                        const msg = JSON.parse(payload.body);
                        // Bộ lọc bảo vệ: tuyệt đối không trộn tin nếu sai roomId
                        if (msg.roomId && msg.roomId !== currentRoomId) return;
                        appendMessage(msg);
                    });

                    // 5. Thông báo nhân viên đã tham gia (1 lần duy nhất cho phòng đang mở)
                    if (!joinedRooms.has(roomId) && room.status !== 'CLOSED') {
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

                supportMessageInput.focus();
            })
            .catch(err => console.error('Lỗi tải lịch sử tin nhắn:', err));
    }

    /** Kết nối WebSocket STOMP qua SockJS và lắng nghe kênh chung /topic/support/rooms */
    function connect() {
        setConnectionStatus('connecting', 'Đang kết nối...');
        const socket = new SockJS('/ws');
        stompClient = Stomp.over(socket);
        stompClient.debug = null;

        stompClient.connect({}, function () {
            setConnectionStatus('connected', 'Trực tuyến (Real-time)');

            // Kênh thông báo chung cập nhật danh sách phòng real-time
            stompClient.subscribe('/topic/support/rooms', function (payload) {
                const summary = JSON.parse(payload.body);
                if (!summary || !summary.roomId) return;

                const isCurrent = (summary.roomId === currentRoomId);
                if (isCurrent && summary.unreadCount > 0 && summary.eventType === 'NEW_MESSAGE') {
                    summary.unreadCount = 0;
                    markRoomRead(currentRoomId);
                }

                upsertRoom(summary);

                if (isCurrent) {
                    updateActiveHeader(roomsMap.get(summary.roomId));
                } else {
                    if (summary.eventType === 'NEW_ROOM') {
                        showToast('Khách hàng mới đang chờ', `${summary.customerName} (${summary.roomId})`);
                    } else if (summary.eventType === 'NEW_MESSAGE'
                        && summary.latestMessage
                        && summary.latestMessage.role === 'CUSTOMER') {
                        showToast(
                            `Tin nhắn mới từ ${summary.customerName}`,
                            summary.latestMessage.content || ''
                        );
                    }
                }

                renderRoomList();
            });

            // Đồng bộ lại danh sách một lần nữa ngay sau khi subscribe xong để không sót khách vào giữa chừng
            loadInitialRooms();
        }, function () {
            setConnectionStatus('disconnected', 'Mất kết nối');
        });
    }

    /** Gửi tin nhắn trả lời của nhân viên hỗ trợ vào đúng phòng đang chọn */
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

    // Khởi tạo: nạp danh sách phòng có sẵn TRƯỚC rồi mới kết nối WebSocket
    loadInitialRooms();
    connect();
})();
