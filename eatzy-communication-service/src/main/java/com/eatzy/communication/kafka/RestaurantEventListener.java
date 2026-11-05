package com.eatzy.communication.kafka;

import com.eatzy.common.email.Email;
import com.eatzy.common.email.EmailFactory;
import com.eatzy.common.event.RestaurantApprovedEvent;
import com.eatzy.communication.designpattern.factory.NotificationFactory;
import com.eatzy.communication.designpattern.factory.SystemNotification;
import com.eatzy.communication.service.EmailSenderService;
import com.eatzy.communication.service.WebSocketService;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Distributed Observer Pattern — Kafka Consumer for restaurant lifecycle events.
 *
 * Listens to the "restaurant-events" topic published by restaurant-service.
 * When a restaurant is approved:
 *   1. Sends a real email to the owner (via EmailSenderService + EmailFactory).
 *   2. Pushes a WebSocket notification to the owner if they are online.
 *
 * restaurant-service does NOT know this class exists — full loose coupling.
 */
@Component
@Slf4j
public class RestaurantEventListener {

    private final EmailSenderService emailSenderService;
    private final WebSocketService webSocketService;
    private final NotificationFactory notificationFactory;
    private final com.eatzy.communication.designpattern.adapter.AuthServiceClient auth;

    public RestaurantEventListener(EmailSenderService emailSenderService,
                                    WebSocketService webSocketService,
                                    NotificationFactory notificationFactory,
                                    com.eatzy.communication.designpattern.adapter.AuthServiceClient auth) {
        this.emailSenderService = emailSenderService;
        this.webSocketService = webSocketService;
        this.notificationFactory = notificationFactory;
        this.auth=auth;
    }

    @KafkaListener(topics = "restaurant-events", groupId = "communication-group",
            containerFactory = "kafkaListenerContainerFactory")
    public void handleRestaurantEvents(Object rawEvent) {
        if (rawEvent instanceof org.apache.kafka.clients.consumer.ConsumerRecord) {
            rawEvent = ((org.apache.kafka.clients.consumer.ConsumerRecord<?, ?>) rawEvent).value();
        }

        log.debug("Received restaurant lifecycle event");

        try {
            ObjectMapper mapper = new ObjectMapper();
            mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
            mapper.registerModule(new JavaTimeModule());

            RestaurantApprovedEvent event = mapper.convertValue(rawEvent, RestaurantApprovedEvent.class);

            if(event==null || event.getOwnerId()==null)throw new IllegalArgumentException("Owner ID required; historical events require reconciliation");
            var owner=auth.getUserById(event.getOwnerId());
            if(owner==null || !(owner.get("email") instanceof String email) || email.isBlank())throw new IllegalStateException("Owner identity unavailable");
            event.setOwnerEmail(email);

            handleRestaurantApproved(event);

        } catch (Exception e) {
            log.error("❌ Error processing restaurant event: {}", e.getMessage(), e);
            throw new IllegalStateException("Notification processing must be retried",e);
        }
    }

    private void handleRestaurantApproved(RestaurantApprovedEvent event) {
        log.info("🎉 Processing restaurant approved event for: {} (ID: {})",
                event.getRestaurantName(), event.getRestaurantId());

        // 1. Send email to restaurant owner via EmailFactory (template from eatzy-common)
        Email email = EmailFactory.createRestaurantApprovedEmail(
                event.getOwnerEmail(),
                event.getRestaurantName()
        );
        emailSenderService.send(email);

        // 2. Push WebSocket notification if owner is online
        try {
            SystemNotification notification = notificationFactory.createSystemNotification(
                    event.getOwnerEmail(),
                    "🎊 Nhà hàng được duyệt!",
                    "Nhà hàng " + event.getRestaurantName() + " đã được phê duyệt. Bạn có thể bắt đầu nhận đơn hàng ngay!",
                    "SUCCESS"
            );
            webSocketService.pushNotification(notification);
            log.info("📡 WebSocket notification sent to owner: {}", event.getOwnerEmail());
        } catch (Exception e) {
            log.warn("⚠️ Failed to push WebSocket notification for restaurant {}: {}",
                    event.getRestaurantId(), e.getMessage());
            // Non-critical — email was already sent
        }
    }
}
