package com.eatzy.restaurant.kafka;

import com.eatzy.common.event.RestaurantApprovedEvent;
import com.eatzy.restaurant.domain.Restaurant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.eatzy.restaurant.kafka.DurableEvents;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class RestaurantEventProducer {
    private static final Logger log = LoggerFactory.getLogger(RestaurantEventProducer.class);
    private final DurableEvents kafkaTemplate;

    public RestaurantEventProducer(DurableEvents kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publishSearchEvent(String action, Long userId, Long restaurantId, List<Long> typeIds) {
        if (userId == null) return;
        Map<String, Object> event = new HashMap<>();
        event.put("ts", java.time.Instant.now().toString());
        event.put("action", action);
        event.put("userId", userId);
        event.put("restaurantId", restaurantId);
        event.put("restaurantTypeIds", typeIds);

        log.info("📤 Publishing Interaction Event for Restaurant {}: {}", action, event);
        kafkaTemplate.append("search_events_topic", null, event);
    }

    /** Sự kiện đổi tồn món (docs/ai-advisor/14, R5). */
    public void publishDishStock(Long dishId, Long restaurantId, int availableQty, int delta, String reason) {
        Map<String, Object> e = new HashMap<>();
        e.put("dishId", dishId);
        e.put("restaurantId", restaurantId);
        e.put("availableQty", availableQty);
        e.put("delta", delta);
        e.put("reason", reason);
        e.put("ts", java.time.Instant.now().toString());
        kafkaTemplate.append("dish_stock_events_topic", String.valueOf(dishId), e);
    }

    /**
     * Distributed Observer Pattern:
     * Publishes a RestaurantApprovedEvent to Kafka so that communication-service
     * can send email + WebSocket notification to the owner.
     * restaurant-service does NOT know about communication-service — loose coupling.
     */
    public void publishRestaurantApproved(Restaurant restaurant) {
        publishDecision(restaurant, null);
    }

    public void publishRestaurantRejected(Restaurant restaurant) {
        publishDecision(restaurant, restaurant.getRejectionReason());
    }

    private void publishDecision(Restaurant restaurant, String rejectionReason) {
        if (restaurant == null) return;

        RestaurantApprovedEvent event = new RestaurantApprovedEvent(
                restaurant.getId(),
                restaurant.getName(),
                null,
                "Owner"
        );
        event.setOwnerId(restaurant.getOwnerId());
        event.setRejectionReason(rejectionReason);

        log.info("📤 Publishing the decision on restaurant {} (ID: {}): {}",
                restaurant.getName(), restaurant.getId(), rejectionReason == null ? "approved" : "rejected");
        kafkaTemplate.append("restaurant-events", null, event);
    }
}
