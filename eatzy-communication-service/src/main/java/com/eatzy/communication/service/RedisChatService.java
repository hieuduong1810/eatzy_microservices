package com.eatzy.communication.service;

import com.eatzy.communication.dto.ChatMessageDTO;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.serializer.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Atomic bounded chat append. Unread cursors use monotonic sequence numbers, not a trimmed list's
 * length.
 */
@Service
public class RedisChatService {
    private static final long TTL = 7 * 24 * 60 * 60;
    private static final int RETAINED = 5000;
    private static final DefaultRedisScript<Long> APPEND =
            new DefaultRedisScript<>(
                    """
            local listType=redis.call('TYPE',KEYS[1]).ok
            local counterType=redis.call('TYPE',KEYS[2]).ok
            if (listType~='none' and listType~='list') or (counterType~='none' and counterType~='string') then
                return redis.error_reply('Invalid chat key type')
            end
            local count=redis.call('GET',KEYS[2])
            if count and (not string.match(count,'^%d+$') or tonumber(count)>=9007199254740990) then
                return redis.error_reply('Invalid chat sequence')
            end
            if not count then redis.call('SET',KEYS[2],redis.call('LLEN',KEYS[1])) end
            redis.call('RPUSH',KEYS[1],ARGV[1])
            redis.call('LTRIM',KEYS[1],-tonumber(ARGV[3]),-1)
            local seq=redis.call('INCR',KEYS[2])
            redis.call('EXPIRE',KEYS[1],ARGV[2])
            redis.call('EXPIRE',KEYS[2],ARGV[2])
            return seq
            """,
                    Long.class);
    private final RedisTemplate<String, Object> redis;
    private final ObjectMapper json;

    public RedisChatService(RedisTemplate<String, Object> redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public void cacheMessage(ChatMessageDTO message) {
        if (message == null
                || message.getOrderId() == null
                || message.getMessage() == null
                || message.getMessage().isBlank()
                || message.getMessage().length() > 4000)
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Chat message must contain 1-4000 characters");
        try {
            String payload = json.writeValueAsString(message);
            if (payload.getBytes(StandardCharsets.UTF_8).length > 16384)
                throw new IllegalArgumentException("Chat payload too large");
            @SuppressWarnings("unchecked")
            RedisSerializer<Object> serializer =
                    (RedisSerializer<Object>) redis.getValueSerializer();
            String encoded = new String(serializer.serialize(payload), StandardCharsets.UTF_8);
            Long seq =
                    redis.execute(
                            APPEND,
                            new StringRedisSerializer(),
                            new GenericToStringSerializer<>(Long.class),
                            List.of(key(message.getOrderId()), counter(message.getOrderId())),
                            encoded,
                            Long.toString(TTL),
                            Integer.toString(RETAINED));
            if (seq == null || seq <= 0)
                throw new IllegalStateException("Chat persistence not acknowledged");
        } catch (Exception failure) {
            throw unavailable();
        }
    }

    public List<ChatMessageDTO> getCachedMessages(Long id, int page, int size) {
        if (page < 0 || page > RETAINED || size < 1 || size > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid chat pagination");
        try {
            long total = getMessageCount(id), offset = (long) page * size;
            if (offset >= total) return List.of();
            List<Object> raw =
                    redis.opsForList()
                            .range(key(id), Math.max(0, total - offset - size), total - offset - 1);
            if (raw == null) return List.of();
            List<ChatMessageDTO> result = new ArrayList<>();
            for (Object item : raw)
                result.add(json.readValue(item.toString(), ChatMessageDTO.class));
            return result;
        } catch (Exception failure) {
            throw unavailable();
        }
    }

    public Long getMessageCount(Long id) {
        try {
            Long value = redis.opsForList().size(key(id));
            return value == null ? 0 : value;
        } catch (Exception failure) {
            throw unavailable();
        }
    }

    public boolean isCached(Long id) {
        try {
            return Boolean.TRUE.equals(redis.hasKey(key(id)));
        } catch (Exception failure) {
            throw unavailable();
        }
    }

    public void deleteChatHistory(Long id) {
        try {
            redis.delete(List.of(key(id), counter(id)));
        } catch (Exception failure) {
            throw unavailable();
        }
    }

    private long sequence(Long id) {
        Object value = redis.opsForValue().get(counter(id));
        return value == null ? getMessageCount(id) : Long.parseLong(value.toString());
    }

    public void markAsRead(Long id, Long user) {
        try {
            redis.opsForValue()
                    .set(readKey(id, user), Long.toString(sequence(id)), TTL, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw unavailable();
        }
    }

    public long getUnreadCount(Long id, Long user) {
        try {
            Object read = redis.opsForValue().get(readKey(id, user));
            long last = read == null ? 0 : Long.parseLong(read.toString());
            return Math.min(getMessageCount(id), Math.max(0, sequence(id) - last));
        } catch (Exception failure) {
            throw unavailable();
        }
    }

    private String key(Long id) {
        return "chat:order:" + id + ":messages";
    }

    private String counter(Long id) {
        return "chat:order:" + id + ":sequence";
    }

    private String readKey(Long id, Long user) {
        return "chat:order:" + id + ":read:" + user;
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "Chat storage is unavailable");
    }
}
