package com.eatzy.communication.service;

import com.fasterxml.jackson.databind.*;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Every live communication replica receives each publication and routes it to its own local
 * sessions.
 */
@Component
public class RedisSocketFanout implements MessageListener {
    public static final String CHANNEL = "eatzy:ws:fanout:v1";

    public record Envelope(String recipient, String destination, JsonNode payload) {}

    private static final Set<String> QUEUES =
            Set.of("/queue/orders", "/queue/system", "/queue/driver-location");
    private final StringRedisTemplate redis;
    private final SimpMessagingTemplate sockets;
    private final ObjectMapper json;

    public RedisSocketFanout(
            StringRedisTemplate redis, SimpMessagingTemplate sockets, ObjectMapper json) {
        this.redis = redis;
        this.sockets = sockets;
        this.json = json;
    }

    public void publish(String recipient, String destination, Object payload) {
        validate(recipient, destination);
        try {
            String body =
                    json.writeValueAsString(
                            new Envelope(recipient, destination, json.valueToTree(payload)));
            if (body.getBytes(StandardCharsets.UTF_8).length > 262144)
                throw new IllegalArgumentException("Notification exceeds limit");
            Long receivers = redis.convertAndSend(CHANNEL, body);
            if (receivers == null || receivers == 0)
                throw new IllegalStateException("No communication subscriber is available");
        } catch (Exception failure) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Realtime transport is unavailable");
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            if (message.getBody().length > 262144)
                throw new IllegalArgumentException("Fanout payload too large");
            Envelope event = json.readValue(message.getBody(), Envelope.class);
            validate(event.recipient(), event.destination());
            sockets.convertAndSendToUser(event.recipient(), event.destination(), event.payload());
        } catch (Exception failure) {
            org.slf4j.LoggerFactory.getLogger(RedisSocketFanout.class)
                    .error(
                            "Realtime fanout delivery failed: {}",
                            failure.getClass().getSimpleName());
        }
    }

    private void validate(String recipient, String destination) {
        if (recipient == null
                || recipient.length() > 320
                || recipient.isBlank()
                || recipient.contains("/")
                || recipient.contains("\\")
                || destination == null
                || !QUEUES.contains(destination)
                        && !destination.matches("^/queue/chat/order/[1-9][0-9]{0,18}(/typing)?$"))
            throw new IllegalArgumentException("Invalid realtime destination");
    }
}
