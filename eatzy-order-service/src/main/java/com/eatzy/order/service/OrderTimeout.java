package com.eatzy.order.service;

import com.eatzy.order.domain.Order;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Rechecked under the Order write lock, after a scheduler's candidate snapshot may have changed. */
public enum OrderTimeout {
    PAYMENT, RESTAURANT_RESPONSE, DRIVER_SEARCH;

    /** Paid online before the restaurant hears of the order. */
    static final List<String> PAID_FIRST = List.of("VNPAY", "SEPAY");
    /** The time to pay does not count against the restaurant. */
    static final Duration PAYMENT_WINDOW = Duration.ofMinutes(15);

    boolean matches(Order order, Instant cutoff) {
        if (cutoff == null) throw new IllegalArgumentException("Timeout cutoff required");
        return switch (this) {
            case PAYMENT -> PAID_FIRST.contains(order.getPaymentMethod()) && "UNPAID".equals(order.getPaymentStatus())
                    && ("PENDING".equals(order.getOrderStatus()) || "PREPARING".equals(order.getOrderStatus()))
                    && before(order.getCreatedAt(), cutoff);
            case RESTAURANT_RESPONSE -> "PENDING".equals(order.getOrderStatus())
                    && before(order.getCreatedAt(), PAID_FIRST.contains(order.getPaymentMethod()) ? cutoff.minus(PAYMENT_WINDOW) : cutoff);
            case DRIVER_SEARCH -> ("PREPARING".equals(order.getOrderStatus()) || "READY".equals(order.getOrderStatus()))
                    && order.getDriverId() == null
                    && before(order.getPreparingAt(), cutoff);
        };
    }
    private static boolean before(Instant value, Instant cutoff) { return value != null && value.isBefore(cutoff); }
}
