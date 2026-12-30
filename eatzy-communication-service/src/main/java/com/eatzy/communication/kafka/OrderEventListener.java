package com.eatzy.communication.kafka;

import com.eatzy.communication.push.OrderNews;
import com.eatzy.communication.push.PushApp;
import com.eatzy.communication.push.PushService;
import com.eatzy.common.dto.StoreMember;
import com.eatzy.common.security.StoreRight;
import com.eatzy.common.security.StoreRole;
import com.eatzy.common.event.OrderDeliveredEvent;
import com.eatzy.communication.designpattern.adapter.AuthServiceClient;
import com.eatzy.communication.designpattern.factory.NotificationFactory;
import com.eatzy.communication.designpattern.factory.OrderNotification;
import com.eatzy.communication.service.WebSocketService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Observer Pattern - Kafka Consumer for order lifecycle events.
 * Pushes WebSocket notifications to relevant users using the Factory Method.
 */
@Component
public class OrderEventListener {

    private static final Logger log = LoggerFactory.getLogger(OrderEventListener.class);

    private final WebSocketService webSocketService;
    private final AuthServiceClient authServiceClient;
    private final com.eatzy.communication.designpattern.adapter.RestaurantServiceClient restaurantServiceClient;
    private final com.eatzy.communication.service.RedisChatService redisChatService;

    private final NotificationFactory notificationFactory;
    private final PushService push;

    public OrderEventListener(WebSocketService webSocketService, AuthServiceClient authServiceClient, com.eatzy.communication.designpattern.adapter.RestaurantServiceClient restaurantServiceClient, com.eatzy.communication.service.RedisChatService redisChatService, NotificationFactory notificationFactory, PushService push) {
        this.webSocketService = webSocketService;
        this.authServiceClient = authServiceClient;
        this.restaurantServiceClient = restaurantServiceClient;
        this.redisChatService = redisChatService;
        this.notificationFactory = notificationFactory;
        this.push = push;
    }

    @KafkaListener(topics = "order-events", groupId = "communication-group", containerFactory = "kafkaListenerContainerFactory")
    public void handleOrderEvents(org.apache.kafka.clients.consumer.ConsumerRecord<String, Object> delivery) {
        Object event = delivery.value();
        String deliveryKey = NotificationDelivery.key(delivery);
        
        log.debug("Received order notification delivery {}", deliveryKey);

        // Convert whatever POJO/Map is received into a Map<String, Object>
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        mapper.configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        mapper.registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        
        Map<String, Object> record;
        try {
            record = mapper.convertValue(event, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Malformed order notification event", e);
        }

        try {
            if (!record.containsKey("orderId"))
                throw new IllegalArgumentException("Order notification identity required");

            Long orderId = getLongValue(record, "orderId");
            String status = record.containsKey("newStatus") ? (String) record.get("newStatus")
                    : record.containsKey("orderStatus") ? (String) record.get("orderStatus")
                    : event instanceof OrderDeliveredEvent ? "DELIVERED" : (String) record.get("status");
            Long customerId = getLongValue(record, "customerId");
            Long restaurantId = getLongValue(record, "restaurantId");
            Long driverId = record.containsKey("driverId") ? getLongValue(record, "driverId") : null;
            if (orderId == null || customerId == null || restaurantId == null || status == null || status.isBlank())
                throw new IllegalArgumentException("Order notification identity, recipients and status are required");

            String message = record.containsKey("message") ? (String) record.get("message")
                    : "There is news about your order";

            var recipients = new java.util.HashSet<Long>();
            var failures = new java.util.ArrayList<RuntimeException>();
            // The names in it are only for the words of the pushes
            var pushed = new java.util.LinkedHashMap<PushApp, Long>();
            Map<String, Object> restaurant = null;
            notifyUser(customerId, orderId, status, message, record, deliveryKey, recipients, failures);
            pushed.put(PushApp.CUSTOMER, customerId);

            // A missing owner must reach DLT, but must not erase delivery to known recipients.
            if (restaurantId != null) {
                try {
                    Map<String, Object> restData = restaurantServiceClient.getRestaurantById(restaurantId);
                    restaurant = restData;
                    Long ownerId = restData == null ? null : getLongValue(restData, "ownerId");
                    if (ownerId == null)
                        throw new IllegalStateException("Restaurant owner identity unavailable");
                    pushed.put(PushApp.RESTAURANT, ownerId);
                    notifyUser(ownerId, orderId, status, message, record, deliveryKey, recipients, failures);
                } catch (RuntimeException e) {
                    failures.add(e);
                }
            }
            java.util.List<StoreMember> staff = java.util.List.of();
            try {
                staff = restaurantServiceClient.getTeam(restaurantId).stream()
                        .filter(member -> member.role() != StoreRole.OWNER && member.role().may(StoreRight.VIEW_ORDERS)).toList();
                for (StoreMember member : staff)
                    notifyUser(member.userId(), orderId, status, message, record, deliveryKey, recipients, failures);
            } catch (RuntimeException e) {
                failures.add(e);
            }
            notifyUser(driverId, orderId, status, message, record, deliveryKey, recipients, failures);
            pushed.put(PushApp.DRIVER, driverId);
            push(pushed, staff, orderId, status, record, restaurant, deliveryKey);
            if (!failures.isEmpty()) {
                var unavailable = new IllegalStateException("One or more notification recipients unavailable");
                failures.forEach(unavailable::addSuppressed);
                throw unavailable;
            }

            // Clean up chat history upon delivery
            if ("DELIVERED".equalsIgnoreCase(status)) {
                redisChatService.deleteChatHistory(orderId);
            }

        } catch (Exception e) {
            log.error("Error processing order event: {}", e.getMessage(), e);
            throw new IllegalStateException("Notification processing must be retried",e);
        }
    }

    /** Never fails the event: at worst a phone stays silent. */
    private void push(Map<PushApp, Long> users, java.util.List<StoreMember> staff, long orderId, String status, Map<String, Object> record,
            Map<String, Object> restaurant, String deliveryKey) {
        try {
            var change = new OrderNews.Change(orderId, text(record, "action"), text(record, "previousStatus"), status,
                    text(restaurant, "name"), driverName(users.get(PushApp.DRIVER), status),
                    record.get("totalAmount") == null ? null : new java.math.BigDecimal(record.get("totalAmount").toString()),
                    Boolean.TRUE.equals(record.get("paidOnline")));
            push.tell(users.get(PushApp.CUSTOMER), deliveryKey, OrderNews.forCustomer(change));
            push.tell(users.get(PushApp.RESTAURANT), deliveryKey, OrderNews.forRestaurant(change));
            for (StoreMember member : staff)
                push.tell(member.userId(), deliveryKey, member.role().may(StoreRight.HANDLE_ORDERS)
                        ? OrderNews.forRestaurant(change) : OrderNews.forKitchen(change));
            push.tell(users.get(PushApp.DRIVER), deliveryKey, OrderNews.forDriver(change));
        } catch (RuntimeException failure) {
            log.warn("Order push skipped: orderId={}, failure={}", orderId, failure.getClass().getSimpleName());
        }
    }

    private String driverName(Long driverId, String status) {
        if (driverId == null || !java.util.Set.of("DRIVER_ASSIGNED", "PICKED_UP", "ARRIVED").contains(status)) return null;
        return text(authServiceClient.getUserById(driverId), "name");
    }

    private static String text(Map<String, Object> map, String key) {
        return map != null && map.get(key) instanceof String value ? value : null;
    }

    private void notifyUser(Long userId, Long orderId, String status, String message,
            Map<String, Object> record, String deliveryKey, java.util.Set<Long> recipients,
            java.util.List<RuntimeException> failures) {
        if (userId == null || !recipients.add(userId)) return;
        try {
            String email = NotificationRecipient.email(authServiceClient, userId);
            OrderNotification notification = notificationFactory.createOrderNotification(email, orderId, status, message, record);
            webSocketService.pushNotification(notification, deliveryKey, userId);
        } catch (RuntimeException failure) {
            failures.add(failure);
        }
    }

    private Long getLongValue(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value == null)
            return null;
        try {
            long id = new java.math.BigDecimal(value.toString()).longValueExact();
            if (id <= 0) throw new IllegalArgumentException("Invalid event identity");
            return id;
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new IllegalArgumentException("Invalid event identity");
        }
    }
}
