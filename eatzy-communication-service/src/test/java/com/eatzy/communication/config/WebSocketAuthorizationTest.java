package com.eatzy.communication.config;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.communication.designpattern.adapter.*;

import org.junit.jupiter.api.*;
import org.springframework.messaging.*;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.messaging.support.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.socket.*;

import java.time.*;
import java.util.*;

class WebSocketAuthorizationTest {
    AuthServiceClient auth = mock(AuthServiceClient.class);
    OrderServiceClient orders = mock(OrderServiceClient.class);
    JwtDecoder decoder = mock(JwtDecoder.class);
    Clock clock = mock(Clock.class);
    Instant now = Instant.parse("2026-10-25T00:00:00Z");
    WebSocketSessionRegistry sessions;
    WebSocketAuthChannelInterceptor guard;

    @BeforeEach
    void setup() {
        when(clock.instant()).thenReturn(now);
        sessions = new WebSocketSessionRegistry(auth, clock);
        guard = new WebSocketAuthChannelInterceptor(decoder, sessions, orders);
        when(auth.getSessionStatus(1L))
                .thenReturn(
                        Map.of(
                                "id",
                                1L,
                                "sessionId",
                                "11111111-1111-1111-1111-111111111111",
                                "isActive",
                                true,
                                "role",
                                Map.of("name", "CUSTOMER", "active", true)));
        when(decoder.decode("access")).thenReturn(token("access", now.plusSeconds(60)));
        when(orders.getOrderById(10L))
                .thenReturn(Map.of("customer", Map.of("id", 1L, "email", "a@example.test")));
    }

    Jwt token(String use, Instant expiry) {
        return Jwt.withTokenValue("test")
                .header("alg", "RS256")
                .subject("a@example.test")
                .expiresAt(expiry)
                .claim("token_use", use).claim("session_id","11111111-1111-1111-1111-111111111111")
                .claim("user", Map.of("id", 1L))
                .claim("permission", List.of("ROLE_CUSTOMER"))
                .build();
    }

    Message<?> frame(StompCommand command, String dest) {
        var a = StompHeaderAccessor.create(command);
        a.setSessionId("s1");
        a.setDestination(dest);
        a.setSubscriptionId("sub1");
        a.setUser(new UsernamePasswordAuthenticationToken("a@example.test", null, List.of()));
        a.setLeaveMutable(true);
        if (command == StompCommand.CONNECT) a.setNativeHeader("Authorization", "Bearer access");
        return MessageBuilder.createMessage(new byte[0], a.getMessageHeaders());
    }

    void connect() {
        guard.preSend(frame(StompCommand.CONNECT, null), null);
    }

    @Test
    void notificationForPriorEmailOwnerIsDroppedWithoutClosingTheCurrentOwnersSession() {
        connect();
        var a = StompHeaderAccessor.create(StompCommand.MESSAGE);
        a.setSessionId("s1");
        a.setHeader(com.eatzy.communication.service.RedisSocketFanout.RECIPIENT_ID_HEADER, 2L);
        a.setLeaveMutable(true);
        assertThat(guard.outbound(MessageBuilder.createMessage(new byte[0], a.getMessageHeaders()))).isNull();
        assertThat(sessions.require("s1").userId()).isEqualTo(1L);
        a.setHeader(com.eatzy.communication.service.RedisSocketFanout.RECIPIENT_ID_HEADER, 1L);
        assertThat(guard.outbound(MessageBuilder.createMessage(new byte[0], a.getMessageHeaders()))).isNotNull();
    }

    @Test
    void validSessionCanSubscribeToItsOwnOrder() {
        connect();
        assertThat(guard.preSend(frame(StompCommand.SUBSCRIBE, "/user/queue/chat/order/10"), null))
                .isNotNull();
    }

    @Test
    void anotherOrdersSubscriptionIsDenied() {
        connect();
        when(orders.getOrderById(10L))
                .thenReturn(Map.of("customer", Map.of("id", 2L, "email", "other@example.test")));
        assertThatThrownBy(
                        () ->
                                guard.preSend(
                                        frame(StompCommand.SUBSCRIBE, "/user/queue/chat/order/10"),
                                        null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void arbitraryBrokerDestinationsCannotBeSubscribedOrInjected() {
        for (var command : List.of(StompCommand.SUBSCRIBE, StompCommand.SEND)) {
            sessions.removed("s1");
            connect();
            assertThatThrownBy(() -> guard.preSend(frame(command, "/queue/private"), null))
                    .isInstanceOf(MessagingException.class);
        }
    }

    @Test
    void explicitOtherUsersDestinationIsDenied() {
        connect();
        assertThatThrownBy(
                        () ->
                                guard.preSend(
                                        frame(
                                                StompCommand.SUBSCRIBE,
                                                "/user/other@example.test/queue/orders"),
                                        null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void customerCannotSubmitDriverLocation() {
        connect();
        assertThatThrownBy(
                        () -> guard.preSend(frame(StompCommand.SEND, "/app/driver/location"), null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void refreshTokenCannotConnectEvenIfDecoderWouldAcceptIt() {
        when(decoder.decode("access")).thenReturn(token("refresh", now.plusSeconds(60)));
        assertThatThrownBy(this::connect).isInstanceOf(MessagingException.class);
    }

    @Test
    void passiveExpiredSessionCannotReceiveAndIsClosed() throws Exception {
        var socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn("s1");
        sessions.opened(socket);
        connect();
        when(clock.instant()).thenReturn(now.plusSeconds(61));
        assertThat(guard.outbound(frame(StompCommand.MESSAGE, "/user/queue/orders"))).isNull();
        verify(socket).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void deactivationBlocksOutgoingDeliveryAfterBoundedCacheWindow() {
        connect();
        when(clock.instant()).thenReturn(now.plusSeconds(6));
        when(auth.getSessionStatus(1L)).thenReturn(Map.of("id", 1L, "isActive", false));
        assertThat(guard.outbound(frame(StompCommand.MESSAGE, "/user/queue/orders"))).isNull();
    }

    @Test
    void disabledRoleOrChangedUserIdentityCannotContinue() {
        connect();
        when(clock.instant()).thenReturn(now.plusSeconds(6));
        when(auth.getSessionStatus(1L))
                .thenReturn(
                        Map.of(
                                "id",
                                1L,
                                "sessionId",
                                "11111111-1111-1111-1111-111111111111",
                                "isActive",
                                true,
                                "role",
                                Map.of("name", "CUSTOMER", "active", false)));
        assertThat(guard.outbound(frame(StompCommand.MESSAGE, "/user/queue/orders"))).isNull();
    }

    @Test
    void authDependencyFailureDoesNotAllowOldSocketToKeepReceiving() {
        connect();
        when(clock.instant()).thenReturn(now.plusSeconds(6));
        when(auth.getSessionStatus(1L)).thenThrow(new IllegalStateException("offline"));
        assertThat(guard.outbound(frame(StompCommand.MESSAGE, "/user/queue/orders"))).isNull();
    }

    @Test void logoutOrNewLoginStopsOldSocketEvenWhenAccountRemainsActive(){
        connect(); when(clock.instant()).thenReturn(now.plusSeconds(6));
        when(auth.getSessionStatus(1L)).thenReturn(Map.of("id",1L,"isActive",true,"sessionId","22222222-2222-2222-2222-222222222222",
            "role",Map.of("name","CUSTOMER","active",true)));
        assertThat(guard.outbound(frame(StompCommand.MESSAGE,"/user/queue/orders"))).isNull();
    }

    @Test
    void expirySweepClosesIdleConnectionWithoutNewFrames() throws Exception {
        var socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn("s1");
        sessions.opened(socket);
        connect();
        when(clock.instant()).thenReturn(now.plusSeconds(61));
        sessions.expireSessions();
        verify(socket).close(CloseStatus.POLICY_VIOLATION);
    }
}
