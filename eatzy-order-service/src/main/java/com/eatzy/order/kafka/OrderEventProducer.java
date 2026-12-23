package com.eatzy.order.kafka;

import com.eatzy.common.event.*;
import com.eatzy.order.domain.OrderOutboxEvent;
import com.eatzy.order.repository.OrderOutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/** Events and domain writes commit together. Delivery is at least once, with stable event IDs. */
@Component
public class OrderEventProducer {
    private final OrderOutboxRepository outbox;
    private final ObjectMapper json;

    public OrderEventProducer(OrderOutboxRepository outbox, ObjectMapper json) {
        this.outbox = outbox;
        this.json = json;
    }

    @Transactional
    public void publishOrderCreated(OrderCreatedEvent event) {
        append("order-events", "order-created", event);
    }

    @Transactional
    public void publishOrderStatusChanged(OrderStatusChangedEvent event) {
        append("order-events", "order-status-changed", event);
    }

    /** Sự kiện giàu thông tin cho Advisor (docs/ai-advisor/contracts/order_status_event.json). */
    @Transactional
    public void publishOrderStatusEvent(Map<String, Object> event) {
        append("order_status_events_topic", String.valueOf(event.get("orderId")), event);
    }

    @Transactional
    public void publishOrderDelivered(OrderDeliveredEvent event) {
        append("order-events", "order-delivered", event);
    }

    @Transactional
    public void publishTrackPlaceOrder(Long customerId, Long restaurantId) {
        append(
                "order_events_topic",
                customerId.toString(),
                Map.of(
                        "eventId",
                        UUID.randomUUID().toString(),
                        "action",
                        "PLACED",
                        "userId",
                        customerId,
                        "restaurantId",
                        restaurantId));
    }

    @Transactional
    public void publishDriverOnlineEvent(DriverOnlineEvent event) {
        append("driver-events", null, event);
    }

    private void append(String topic, String key, Object event) {
        try {
            OrderOutboxEvent row = new OrderOutboxEvent();
            row.setTopic(topic);
            row.setMessageKey(key);
            row.setPayloadType(event instanceof Map ? "java.util.Map" : event.getClass().getName());
            row.setPayload(json.writeValueAsString(event));
            outbox.save(row);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize order event", e);
        }
    }
}
