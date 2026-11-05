package com.eatzy.communication.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * WebSocket STOMP configuration for Microservices architecture.
 *
 * <p>Authentication is handled at the STOMP protocol level via {@link
 * WebSocketAuthChannelInterceptor} instead of HTTP handshake, making it compatible with any
 * transport (WebSocket, SockJS, etc.).
 *
 * <p>Flow: Client connects to /ws → sends STOMP CONNECT with JWT → gets authenticated.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    @org.springframework.beans.factory.annotation.Value(
            "${APP_ALLOWED_ORIGINS:http://localhost:3000,http://localhost:3001,http://localhost:3002,http://localhost:3003,http://localhost:3004}")
    private String allowedOrigins;

    private final WebSocketAuthChannelInterceptor authChannelInterceptor;
    private final WebSocketSessionRegistry sessions;

    public WebSocketConfig(
            WebSocketAuthChannelInterceptor authChannelInterceptor,
            WebSocketSessionRegistry sessions) {
        this.authChannelInterceptor = authChannelInterceptor;
        this.sessions = sessions;
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        // Enable simple in-memory broker for /topic (broadcast) and /queue (point-to-point)
        config.enableSimpleBroker("/topic", "/queue");
        // Prefix for @MessageMapping endpoints
        config.setApplicationDestinationPrefixes("/app");
        // Prefix for user-specific destinations (convertAndSendToUser)
        config.setUserDestinationPrefix("/user");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Single STOMP endpoint with SockJS fallback
        registry.addEndpoint("/ws").setAllowedOrigins(allowedOrigins.split(",")).withSockJS();
    }

    @Override
    public void configureWebSocketTransport(
            org.springframework.web.socket.config.annotation.WebSocketTransportRegistration
                    registration) {
        registration
                .setMessageSizeLimit(16384)
                .setSendBufferSizeLimit(65536)
                .setSendTimeLimit(10000)
                .setTimeToFirstMessage(10000);
        registration.addDecoratorFactory(
                handler ->
                        new org.springframework.web.socket.handler.WebSocketHandlerDecorator(
                                handler) {
                            @Override
                            public void afterConnectionEstablished(
                                    org.springframework.web.socket.WebSocketSession session)
                                    throws Exception {
                                sessions.opened(session);
                                if (session.isOpen()) super.afterConnectionEstablished(session);
                            }

                            @Override
                            public void afterConnectionClosed(
                                    org.springframework.web.socket.WebSocketSession session,
                                    org.springframework.web.socket.CloseStatus status)
                                    throws Exception {
                                sessions.removed(session.getId());
                                super.afterConnectionClosed(session, status);
                            }
                        });
    }

    @Override
    public void configureClientOutboundChannel(ChannelRegistration registration) {
        registration.taskExecutor().corePoolSize(4).maxPoolSize(16).queueCapacity(1000);
        registration.interceptors(
                new org.springframework.messaging.support.ChannelInterceptor() {
                    @Override
                    public org.springframework.messaging.Message<?> preSend(
                            org.springframework.messaging.Message<?> message,
                            org.springframework.messaging.MessageChannel channel) {
                        return authChannelInterceptor.outbound(message);
                    }
                });
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.taskExecutor().corePoolSize(4).maxPoolSize(16).queueCapacity(1000);
        // Register the STOMP-level authentication interceptor
        // This intercepts STOMP CONNECT frames to validate JWT and set Principal
        registration.interceptors(authChannelInterceptor);
    }
}
