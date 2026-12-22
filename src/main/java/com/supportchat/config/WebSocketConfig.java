package com.supportchat.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * Cấu hình WebSocket sử dụng giao thức STOMP (Simple Text Oriented Messaging Protocol)
 * kết hợp SockJS fallback trong Spring Boot.
 *
 * Cơ chế hoạt động:
 * 1. Client kết nối HTTP Handshake tới endpoint "/ws" để nâng cấp (Upgrade) lên kết nối WebSocket.
 * 2. Giao thức STOMP chạy trên nền WebSocket để định tuyến message theo cơ chế Publish/Subscribe.
 * 3. Message Broker đóng vai trò trung gian chuyển tiếp tin nhắn từ server tới tất cả client đã đăng ký (subscribe).
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    /**
     * Đăng ký endpoint để trình duyệt (client) khởi tạo kết nối WebSocket.
     * - "/ws": đường dẫn kết nối (ví dụ: new SockJS('/ws')).
     * - setAllowedOriginPatterns("*"): cho phép kết nối từ các nguồn origin khác nhau khi test/demo.
     * - withSockJS(): kích hoạt SockJS fallback (tự động chuyển sang HTTP Long Polling/Streaming
     *   nếu trình duyệt cũ hoặc tường lửa/proxy chặn WebSocket thuần).
     */
    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns("*")
                .withSockJS();
    }

    /**
     * Cấu hình Message Broker để định tuyến tin nhắn giữa client và server:
     * - setApplicationDestinationPrefixes("/app"):
     *   Các tin nhắn client gửi lên với tiền tố "/app" sẽ được chuyển tới các method
     *   có annotation @MessageMapping trong Controller (ví dụ: /app/chat.sendMessage/{roomId}).
     * - enableSimpleBroker("/topic", "/queue"):
     *   Bật In-Memory Message Broker cho phép server gửi/broadcast tin nhắn về client:
     *     + "/topic": dùng cho kênh công khai/nhóm (1-nhiều, ví dụ: /topic/room/{roomId}).
     *     + "/queue": dùng cho kênh riêng tư (1-1, ví dụ gửi tới từng user cụ thể).
     * - setUserDestinationPrefix("/user"):
     *   Tiền tố hỗ trợ Spring định tuyến tin nhắn riêng 1-1 qua convertAndSendToUser().
     */
    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.setApplicationDestinationPrefixes("/app");
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setUserDestinationPrefix("/user");
    }
}
