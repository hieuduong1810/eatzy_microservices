package com.eatzy.restaurant.ops.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Trừ kho nguyên liệu khi đơn DELIVERED (docs/ai-advisor/14, R2). Idempotent theo orderId.
 *
 * <p>Không bắt lỗi ở đây: KafkaFailureConfiguration thử lại rồi chuyển sang hàng đợi thư chết, nên
 * cơ sở dữ liệu tạm ngưng không làm mất lượt trừ kho và tin hỏng không chặn phân vùng.
 */
@Service
public class OrderStatusStockListener {
    private static final Logger log = LoggerFactory.getLogger(OrderStatusStockListener.class);
    private final OpsService ops;

    public OrderStatusStockListener(OpsService ops) { this.ops = ops; }

    @SuppressWarnings("unchecked")
    @KafkaListener(topics = "order_status_events_topic", groupId = "restaurant-stock-group")
    public void onOrderStatus(Map<String, Object> event) {
        if (!"DELIVERED".equals(event.get("status"))) return;
        Long orderId = ((Number) event.get("orderId")).longValue();
        Long restaurantId = ((Number) event.get("restaurantId")).longValue();
        Map<Long, Integer> qty = new HashMap<>();
        for (Map<String, Object> it : (List<Map<String, Object>>) event.get("items"))
            qty.merge(((Number) it.get("dishId")).longValue(), ((Number) it.get("qty")).intValue(), Integer::sum);
        Instant ts = event.get("ts") != null ? Instant.parse(event.get("ts").toString()) : Instant.now();
        int n = ops.consumeForOrder(restaurantId, orderId, qty, ts);
        if (n > 0) log.info("Took {} ingredients out of the stock for order {}", n, orderId);
    }
}
