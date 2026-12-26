package com.eatzy.order.service;

import com.eatzy.order.domain.Order;
import com.eatzy.order.domain.OrderItem;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Mốc thời gian và sự kiện giàu thông tin cho Eatzy Advisor (docs/ai-advisor/14, O1-O3). Mọi nơi
 * đổi trạng thái đơn (lệnh của quán, tài xế và Saga) đều phải đi qua đây trong cùng giao dịch,
 * nếu không restaurant-service sẽ không trừ kho nguyên liệu.
 */
final class OrderStatusEvents {
    private OrderStatusEvents() {}

    static Map<String, Object> record(Order order, String previousStatus) {
        Instant now = Instant.now();
        switch (String.valueOf(order.getOrderStatus())) {
            case "PREPARING" -> {
                if (order.getAcceptedAt() == null) order.setAcceptedAt(now);
            }
            case "READY" -> {
                if (order.getReadyAt() == null) order.setReadyAt(now);
            }
            case "PICKED_UP" -> {
                if (order.getPickedUpAt() == null) order.setPickedUpAt(now);
            }
            default -> {}
        }
        List<Map<String, Object>> items = new ArrayList<>();
        if (order.getOrderItems() != null)
            for (OrderItem item : order.getOrderItems()) {
                Map<String, Object> line = new HashMap<>();
                line.put("dishId", item.getDishId());
                line.put("qty", item.getQuantity());
                line.put("priceAtPurchase", item.getPriceAtPurchase());
                items.add(line);
            }
        Map<String, Object> event = new HashMap<>();
        event.put("orderId", order.getId());
        event.put("restaurantId", order.getRestaurantId());
        event.put("customerId", order.getCustomerId());
        event.put("status", order.getOrderStatus());
        event.put("prevStatus", previousStatus);
        event.put("ts", now.toString());
        event.put("items", items);
        event.put("subtotal", order.getSubtotal());
        event.put("discountAmount", order.getDiscountAmount());
        event.put(
                "voucherIds",
                order.getVoucherIds() == null ? List.of() : new ArrayList<>(order.getVoucherIds()));
        event.put("cancellationReason", order.getCancellationReason());
        event.put("cancelledBy", order.getCancelledBy());
        return event;
    }

    /** Ai hủy: quán từ chối thì ghi rejectedAt, khách hoặc hệ thống hủy thì ghi cancelledAt. */
    static void cancelled(Order order, String by) {
        if (order.getCancelledBy() != null) return;
        order.setCancelledBy(by);
        if ("RESTAURANT".equals(by)) order.setRejectedAt(Instant.now());
        else order.setCancelledAt(Instant.now());
    }
}
