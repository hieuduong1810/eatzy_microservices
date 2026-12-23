package com.eatzy.communication.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.service.RedisGeoService;
import com.eatzy.communication.config.WebSocketSessionRegistry;
import com.eatzy.communication.designpattern.adapter.*;
import com.eatzy.communication.designpattern.factory.NotificationFactory;
import com.eatzy.communication.dto.DriverLocationUpdate;
import com.eatzy.communication.service.WebSocketService;

import org.junit.jupiter.api.*;
import org.springframework.security.oauth2.jwt.Jwt;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

class DriverLocationControllerTest {
    AuthServiceClient auth = mock(AuthServiceClient.class);
    OrderServiceClient orders = mock(OrderServiceClient.class);
    RedisGeoService geo = mock(RedisGeoService.class);
    WebSocketService sockets = mock(WebSocketService.class);
    NotificationFactory notifications = mock(NotificationFactory.class);
    WebSocketSessionRegistry sessions = new WebSocketSessionRegistry(auth);
    DriverLocationController controller =
            new DriverLocationController(geo, sockets, auth, orders, notifications, sessions);

    @BeforeEach
    void setup() {
        when(auth.getSessionStatus(9L))
                .thenReturn(
                        Map.of(
                                "id",
                                9L,
                                "sessionId",
                                "11111111-1111-1111-1111-111111111111",
                                "isActive",
                                true,
                                "role",
                                Map.of("name", "DRIVER", "active", true)));
        sessions.authenticate(
                "s",
                Jwt.withTokenValue("test")
                        .header("alg", "RS256")
                        .subject("driver@test.invalid")
                        .expiresAt(Instant.now().plusSeconds(100))
                        .claim("token_use", "access").claim("session_id","11111111-1111-1111-1111-111111111111")
                        .claim("user", Map.of("id", 9L))
                        .claim("permission", List.of("ROLE_DRIVER"))
                        .build());
        when(auth.getDriverProfileByUserId(9L))
                .thenReturn(Map.of("isActive", true, "status", "AVAILABLE"));
        when(orders.getDriverLocationTarget(9L)).thenReturn(Map.of());
    }

    DriverLocationUpdate point() {
        return new DriverLocationUpdate(
                new BigDecimal("10.5"), new BigDecimal("106.5"), Instant.EPOCH);
    }

    void send(DriverLocationUpdate point) {
        controller.updateDriverLocation(point, () -> "driver@test.invalid", "s");
    }

    @Test
    void updateUsesSessionIdentityAndCoalescesRapidFrames() {
        var point = point();
        send(point);
        send(point());
        verify(geo, times(1))
                .updateDriverLocation(9L, new BigDecimal("10.5"), new BigDecimal("106.5"));
        verify(orders, times(1)).getDriverLocationTarget(9L);
        assertThat(point.getTimestamp()).isAfter(Instant.EPOCH);
    }

    @Test
    void spoofedPrincipalCannotWrite() {
        assertThatThrownBy(
                        () ->
                                controller.updateDriverLocation(
                                        point(), () -> "other@test.invalid", "s"))
                .hasMessageContaining("Driver session");
        verifyNoInteractions(geo, orders);
    }

    @Test
    void invalidCoordinatesCannotWrite() {
        var p = point();
        p.setLatitude(new BigDecimal("90"));
        assertThatThrownBy(() -> send(p)).hasMessageContaining("coordinates");
        verifyNoInteractions(geo, orders);
    }

    @Test
    void offlineDriverIsRemovedAndCannotBroadcast() {
        when(auth.getDriverProfileByUserId(9L))
                .thenReturn(Map.of("isActive", true, "status", "OFFLINE"));
        assertThatThrownBy(() -> send(point())).hasMessageContaining("offline");
        verify(geo).removeDriverLocation(9L);
        verifyNoInteractions(orders, sockets);
    }

    @Test
    void dependencyFailureCannotBecomeSuccessfulEmptyRecipient() {
        when(orders.getDriverLocationTarget(9L)).thenThrow(new IllegalStateException("down"));
        assertThatThrownBy(() -> send(point())).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(geo, sockets);
    }

    @Test
    void failedAttemptAlsoThrottlesSubsequentFrames() {
        when(orders.getDriverLocationTarget(9L)).thenThrow(new IllegalStateException("down"));
        assertThatThrownBy(() -> send(point())).isInstanceOf(IllegalStateException.class);
        assertThatCode(() -> send(point())).doesNotThrowAnyException();
        verify(orders, times(1)).getDriverLocationTarget(9L);
        verifyNoInteractions(geo, sockets);
    }

    @Test
    void concurrentFrameDoesNotWaitForOrDuplicateAnInFlightRpc() throws Exception {
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        when(orders.getDriverLocationTarget(9L))
                .thenAnswer(
                        invocation -> {
                            entered.countDown();
                            if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS))
                                throw new IllegalStateException("test timed out");
                            return Map.of();
                        });
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> send(point()));
            assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var second = pool.submit(() -> send(point()));
            second.get(2, java.util.concurrent.TimeUnit.SECONDS);
            release.countDown();
            first.get(5, java.util.concurrent.TimeUnit.SECONDS);
            verify(orders, times(1)).getDriverLocationTarget(9L);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void recipientAlwaysComesFromOrderProjection() {
        when(orders.getDriverLocationTarget(9L))
                .thenReturn(Map.of("orderId", 10L, "customerEmail", "customer@test.invalid"));
        send(point());
        verify(notifications)
                .createDriverLocationNotification(
                        "customer@test.invalid", new BigDecimal("10.5"), new BigDecimal("106.5"));
    }
}
