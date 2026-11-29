package com.eatzy.communication.kafka;

import com.eatzy.communication.designpattern.factory.NotificationFactory;
import com.eatzy.communication.designpattern.factory.SystemNotification;
import com.eatzy.communication.service.WebSocketService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Observer Pattern - Kafka Consumer for user events.
 */
@Component
public class UserEventListener {

    private static final Logger log = LoggerFactory.getLogger(UserEventListener.class);

    private final WebSocketService webSocketService;

    private final NotificationFactory notificationFactory;
    private final com.eatzy.communication.designpattern.adapter.AuthServiceClient auth;

    public UserEventListener(WebSocketService webSocketService, NotificationFactory notificationFactory,
            com.eatzy.communication.designpattern.adapter.AuthServiceClient auth) {
        this.webSocketService = webSocketService;
        this.notificationFactory = notificationFactory;
        this.auth = auth;
    }

    @KafkaListener(topics = "user-events", groupId = "communication-group")
    public void handleUserEvents(org.apache.kafka.clients.consumer.ConsumerRecord<String, Object> delivery) {
        Object event = delivery.value();
        String deliveryKey = NotificationDelivery.key(delivery);
        
        log.debug("Received user notification delivery {}", deliveryKey);
        
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        mapper.configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        mapper.registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        
        Map<String, Object> record;
        try {
            record = mapper.convertValue(event, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Malformed user notification event", e);
        }
        
        try {
            if (record.containsKey("isActive") && Boolean.FALSE.equals(record.get("isActive"))) {
                // User deactivated -> send system notification requiring them to log out or indicating account closure
                long userId = NotificationRecipient.id(record.get("userId"));
                String email = NotificationRecipient.email(auth, userId);
                if (email != null && !email.isBlank()) {
                    SystemNotification notification = notificationFactory.createSystemNotification(
                            email, "Account Deactivated", "Your account has been deactivated. Please contact support.", "ERROR"
                    );
                    webSocketService.pushNotification(notification, deliveryKey, userId);
                } else throw new IllegalArgumentException("Notification recipient required");
            }
        } catch (Exception e) {
            log.error("Error processing user event: {}", e.getMessage(), e);
            throw new IllegalStateException("Notification processing must be retried",e);
        }
    }
}
