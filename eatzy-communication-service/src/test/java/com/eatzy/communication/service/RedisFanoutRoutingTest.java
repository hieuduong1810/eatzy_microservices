package com.eatzy.communication.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;

/** Routing/identity checks run without a Redis server; pub/sub integration has its own fixture. */
class RedisFanoutRoutingTest {
    @Test
    void legacyOrderNotificationCannotBeDeliveredByEmailAlone() {
        var redis = mock(StringRedisTemplate.class);
        var router = mock(SimpMessagingTemplate.class);
        var transport = new RedisSocketFanout(redis, router, new ObjectMapper());
        assertThatThrownBy(() -> transport.publish("reused@example.test", "/queue/orders", Map.of("orderId", 42)))
                .isInstanceOf(IllegalArgumentException.class);
        transport.onMessage(new org.springframework.data.redis.connection.DefaultMessage(new byte[0],
                "{\"recipient\":\"reused@example.test\",\"destination\":\"/queue/orders\",\"payload\":{\"orderId\":42}}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)), null);
        verifyNoInteractions(redis, router);
    }

    @Test
    void stableRecipientIdSurvivesRedisJsonAndBecomesAnInternalOutboundHeader() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.convertAndSend(anyString(), anyString())).thenReturn(1L);
        var router = mock(SimpMessagingTemplate.class);
        var transport = new RedisSocketFanout(redis, router, new ObjectMapper());
        transport.publish("reused@example.test", "/queue/orders", Map.of("orderId", 42), 7L);
        var body = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(eq(RedisSocketFanout.CHANNEL), body.capture());
        transport.onMessage(new org.springframework.data.redis.connection.DefaultMessage(
                RedisSocketFanout.CHANNEL.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                body.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8)), null);
        verify(router).convertAndSendToUser(eq("reused@example.test"), eq("/queue/orders"), any(),
                org.mockito.ArgumentMatchers.<Map<String, Object>>argThat(
                        headers -> Long.valueOf(7L).equals(headers.get(RedisSocketFanout.RECIPIENT_ID_HEADER))));
    }

    @Test
    void invalidBrokerDestinationIsRejectedBeforeRedisPublication() {
        var redis = mock(StringRedisTemplate.class);
        var transport =
                new RedisSocketFanout(redis, mock(SimpMessagingTemplate.class), new ObjectMapper());
        assertThatThrownBy(() -> transport.publish("a@example.test", "/topic/all", Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(redis);
    }
}
