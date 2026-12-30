package com.eatzy.communication.kafka;

import com.eatzy.communication.push.PushApp;
import com.eatzy.communication.push.PushNews;
import com.eatzy.communication.push.PushService;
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
 * When an administrator has approved or refused a restaurant:
 *   1. Persists the notification before attempting its WebSocket publication.
 *   2. Sends email; an SMTP outage must not erase the owner's durable inbox entry.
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
    private final PushService push;

    public RestaurantEventListener(EmailSenderService emailSenderService,
                                    WebSocketService webSocketService,
                                    NotificationFactory notificationFactory,
                                    com.eatzy.communication.designpattern.adapter.AuthServiceClient auth, PushService push) {
        this.emailSenderService = emailSenderService;
        this.webSocketService = webSocketService;
        this.notificationFactory = notificationFactory;
        this.auth=auth;
        this.push=push;
    }

    @KafkaListener(topics = "restaurant-events", groupId = "communication-group",
            containerFactory = "kafkaListenerContainerFactory")
    public void handleRestaurantEvents(org.apache.kafka.clients.consumer.ConsumerRecord<String, Object> delivery) {
        Object rawEvent = delivery.value();

        log.debug("Received restaurant lifecycle event");

        try {
            ObjectMapper mapper = new ObjectMapper();
            mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
            mapper.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
            mapper.registerModule(new JavaTimeModule());

            RestaurantApprovedEvent event = mapper.convertValue(rawEvent, RestaurantApprovedEvent.class);

            if(event==null || event.getOwnerId()==null)throw new IllegalArgumentException("Owner ID required; historical events require reconciliation");
            long ownerId = NotificationRecipient.id(event.getOwnerId());
            event.setOwnerEmail(NotificationRecipient.email(auth, ownerId));

            tellOwner(event, NotificationDelivery.key(delivery));

        } catch (Exception e) {
            log.error("❌ Error processing restaurant event: {}", e.getMessage(), e);
            throw new IllegalStateException("Notification processing must be retried",e);
        }
    }

    private void tellOwner(RestaurantApprovedEvent event, String deliveryKey) {
        String store = event.getRestaurantName();
        String reason = event.getRejectionReason();
        boolean isApproved = reason == null;
        log.info("Processing the decision on restaurant {} (ID: {}): {}",
                store, event.getRestaurantId(), isApproved ? "approved" : "rejected");

        // Persist first, so users can read the inbox while SMTP is unavailable.
        try {
            SystemNotification notification = notificationFactory.createSystemNotification(
                    event.getOwnerEmail(),
                    isApproved ? "🎊 Your store is approved!" : "Your store was not approved yet",
                    isApproved
                            ? store + " is approved. You can start taking orders now!"
                            : store + ": " + reason,
                    isApproved ? "SUCCESS" : "WARNING"
            );
            webSocketService.pushNotification(notification, deliveryKey, event.getOwnerId());
            push.tell(event.getOwnerId(), deliveryKey, new PushNews(PushApp.RESTAURANT, "store-" + event.getRestaurantId(),
                    isApproved ? "Your store was approved" : "Your store was not approved yet",
                    isApproved ? store + " can take orders now." : reason, PushApp.RESTAURANT.home(),
                    java.time.Duration.ofDays(1)));
            log.info("Processed notification for restaurant {}", event.getRestaurantId());
        } catch (Exception e) {
            log.warn("⚠️ Failed to push WebSocket notification for restaurant {}: {}",
                    event.getRestaurantId(), e.getMessage());
            throw new IllegalStateException("Notification persistence/delivery must be retried", e);
        }
        Email email = isApproved
                ? EmailFactory.createRestaurantApprovedEmail(event.getOwnerEmail(), store)
                : EmailFactory.createRestaurantRejectedEmail(event.getOwnerEmail(), store, reason);
        emailSenderService.send(email);
    }
}
