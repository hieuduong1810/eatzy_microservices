package com.eatzy.restaurant.service;

import com.eatzy.restaurant.client.OrderServiceClient;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

/** Delivered orders of every restaurant, asked for at most once a minute. */
@Component
public class DeliveredOrders {
    private static final Logger log = LoggerFactory.getLogger(DeliveredOrders.class);
    private static final long KEEP_NANOS = 60_000_000_000L;

    private final OrderServiceClient orders;
    private final LongSupplier nanos;
    private Map<Long, Long> counts;
    private long askedAt;
    private boolean asked;

    @org.springframework.beans.factory.annotation.Autowired
    public DeliveredOrders(OrderServiceClient orders) {
        this(orders, System::nanoTime);
    }

    DeliveredOrders(OrderServiceClient orders, LongSupplier nanos) {
        this.orders = orders;
        this.nanos = nanos;
    }

    /** By restaurant id. The last known numbers while the order service is away, null before there are any. */
    public synchronized Map<Long, Long> byRestaurant() {
        if (asked && nanos.getAsLong() - askedAt < KEEP_NANOS) return counts;
        try {
            counts = orders.deliveredCounts().stream()
                    .collect(Collectors.toMap(
                            OrderServiceClient.DeliveredCount::restaurantId, OrderServiceClient.DeliveredCount::orders));
        } catch (RuntimeException failure) {
            log.warn("Delivered orders not refreshed: failure={}", failure.getClass().getSimpleName());
        }
        asked = true;
        askedAt = nanos.getAsLong();
        return counts;
    }
}
