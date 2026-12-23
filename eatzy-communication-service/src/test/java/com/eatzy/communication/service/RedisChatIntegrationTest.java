package com.eatzy.communication.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.communication.dto.ChatMessageDTO;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.*;

import java.time.Instant;
import java.util.*;

/** Only targets the dedicated disposable Redis fixture; never the application's Redis database. */
@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_REDIS", matches = "true")
class RedisChatIntegrationTest {
    static LettuceConnectionFactory connection;
    static RedisTemplate<String, Object> redis;
    RedisChatService service;
    Long order;

    @BeforeAll
    static void connect() {
        connection = new LettuceConnectionFactory("127.0.0.1", 16379);
        connection.afterPropertiesSet();
        connection.start();
        redis = new RedisTemplate<>();
        redis.setConnectionFactory(connection);
        redis.setKeySerializer(new StringRedisSerializer());
        redis.setValueSerializer(new GenericJackson2JsonRedisSerializer());
        redis.afterPropertiesSet();
    }

    @AfterAll
    static void stop() {
        connection.destroy();
    }

    @BeforeEach
    void setup() {
        service = new RedisChatService(redis, new ObjectMapper().findAndRegisterModules());
        order = Math.abs(UUID.randomUUID().getMostSignificantBits());
    }

    @AfterEach
    void cleanup() {
        redis.delete(
                List.of(
                        "chat:order:" + order + ":messages",
                        "chat:order:" + order + ":sequence",
                        "chat:order:" + order + ":read:1"));
    }

    ChatMessageDTO message(int i) {
        var m = new ChatMessageDTO();
        m.setOrderId(order);
        m.setSenderId(1L);
        m.setMessage("Message " + i);
        m.setMessageType("TEXT");
        m.setTimestamp(Instant.now());
        return m;
    }

    @Test
    void acknowledgedWriteIsReadableWithExistingSerializer() {
        service.cacheMessage(message(1));
        assertThat(service.getMessageCount(order)).isOne();
        assertThat(service.getCachedMessages(order, 0, 50))
                .extracting(ChatMessageDTO::getMessage)
                .containsExactly("Message 1");
        assertThat(redis.getExpire("chat:order:" + order + ":messages")).isPositive();
    }

    @Test
    void retentionIsBoundedAndUnreadCursorDoesNotBreakWhenListTrims() {
        for (int i = 0; i < 4999; i++) service.cacheMessage(message(i));
        service.markAsRead(order, 1L);
        for (int i = 4999; i < 5005; i++) service.cacheMessage(message(i));
        assertThat(service.getMessageCount(order)).isEqualTo(5000);
        assertThat(service.getUnreadCount(order, 1L)).isEqualTo(6);
        service.markAsRead(order, 1L);
        assertThat(service.getUnreadCount(order, 1L)).isZero();
    }

    @Test
    void corruptedCounterFailsBeforeAppendingAnything() {
        redis.opsForValue().set("chat:order:" + order + ":sequence", "not-a-counter");
        assertThatThrownBy(() -> service.cacheMessage(message(1))).hasMessageContaining("503");
        assertThat(redis.opsForList().size("chat:order:" + order + ":messages")).isZero();
    }

    @Test
    void invalidPaginationIsRejectedBeforeRedisWork() {
        assertThatThrownBy(() -> service.getCachedMessages(order, -1, 50))
                .hasMessageContaining("400");
        assertThatThrownBy(() -> service.getCachedMessages(order, Integer.MAX_VALUE, 50))
                .hasMessageContaining("400");
        assertThatThrownBy(() -> service.getCachedMessages(order, 0, 10000))
                .hasMessageContaining("400");
    }
}
