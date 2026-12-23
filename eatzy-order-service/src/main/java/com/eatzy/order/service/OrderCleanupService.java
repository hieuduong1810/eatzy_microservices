package com.eatzy.order.service;

import com.eatzy.order.designpattern.adapter.AuthServiceClient;
import com.eatzy.order.domain.Order;
import com.eatzy.order.repository.OrderRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** Scheduled cleanup service for stale/expired orders. Ported from monolith OrderCleanupService. */
@Service
public class OrderCleanupService {

    private static final Logger log = LoggerFactory.getLogger(OrderCleanupService.class);

    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final java.util.function.LongSupplier monotonic;
    private static final long WORK_BUDGET_NANOS = java.util.concurrent.TimeUnit.SECONDS.toNanos(30);

    @Value("${app.cleanup.vnpay-expiry-minutes:15}")
    private int vnpayExpiryMinutes;

    @Value("${app.cleanup.restaurant-timeout-minutes:15}")
    private int restaurantTimeoutMinutes;

    @Value("${app.cleanup.driver-timeout-minutes:30}")
    private int driverTimeoutMinutes;

    @Value("${app.cleanup.driver-accept-timeout-seconds:30}")
    private int driverAcceptTimeoutSeconds;

    @org.springframework.beans.factory.annotation.Autowired
    public OrderCleanupService(OrderRepository repository, OrderService orders, AuthServiceClient auth) {
        this(repository, orders, auth, System::nanoTime);
    }

    OrderCleanupService(OrderRepository repository, OrderService orders, AuthServiceClient auth,
                        java.util.function.LongSupplier monotonic) {
        this.orderRepository = repository;
        this.orderService = orders;
        this.monotonic = monotonic;
    }

    private boolean withinBudget(long started) { return monotonic.getAsLong() - started < WORK_BUDGET_NANOS; }
    private org.springframework.data.domain.Pageable page(String timestamp) {
        return org.springframework.data.domain.PageRequest.of(0, 100, org.springframework.data.domain.Sort.by(timestamp, "id"));
    }
    private void cancelBatch(List<Order> candidates, OrderTimeout timeout, Instant cutoff, String reason, long started) {
        for (Order candidate : candidates) {
            if (!withinBudget(started)) return;
            try {
                if (orderService.cancelExpiredOrder(candidate.getId(), timeout, cutoff, reason))
                    log.info("Timeout cancellation requested: orderId={}, rule={}", candidate.getId(), timeout);
            } catch (Exception failure) {
                log.warn("Timeout cancellation deferred: orderId={}, rule={}, failure={}",
                        candidate.getId(), timeout, failure.getClass().getSimpleName());
            }
        }
    }

    @Scheduled(fixedRate = 300000)
    public void cleanupExpiredVNPayOrders() {
        long started = monotonic.getAsLong();
        try {
            Instant cutoff = Instant.now().minus(vnpayExpiryMinutes, ChronoUnit.MINUTES);
            var candidates = orderRepository.findByPaymentMethodAndPaymentStatusAndRequestKeyIsNotNullAndCreatedAtBefore(
                    "VNPAY", "UNPAID", cutoff, page("createdAt"));
            cancelBatch(candidates, OrderTimeout.PAYMENT, cutoff, "Payment window expired", started);
        } catch (Exception failure) {
            log.warn("Payment timeout scan deferred: failure={}", failure.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedRate = 300000)
    public void autoCancelStaleOrders() {
        long started = monotonic.getAsLong();
        try {
            Instant restaurantCutoff = Instant.now().minus(restaurantTimeoutMinutes, ChronoUnit.MINUTES);
            var pending = orderRepository.findByOrderStatusAndRequestKeyIsNotNullAndCreatedAtBefore(
                    "PENDING", restaurantCutoff, page("createdAt"));
            cancelBatch(pending, OrderTimeout.RESTAURANT_RESPONSE, restaurantCutoff, "Restaurant did not respond in time", started);
            if (!withinBudget(started)) return;
            Instant driverCutoff = Instant.now().minus(driverTimeoutMinutes, ChronoUnit.MINUTES);
            var preparing = orderRepository.findByOrderStatusAndDriverIdIsNullAndRequestKeyIsNotNullAndPreparingAtBefore(
                    "PREPARING", driverCutoff, page("preparingAt"));
            cancelBatch(preparing, OrderTimeout.DRIVER_SEARCH, driverCutoff, "No driver available", started);
        } catch (Exception failure) {
            log.warn("Order timeout scan deferred: failure={}", failure.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedRate = 10000)
    public void autoAcceptUnrespondedOrders() {
        long started = monotonic.getAsLong();
        try {
            Instant cutoff = Instant.now().minus(driverAcceptTimeoutSeconds, ChronoUnit.SECONDS);
            var candidates = orderRepository.findByOrderStatusInAndDriverIdIsNotNullAndRequestKeyIsNotNullAndAssignedAtBefore(
                    List.of("PREPARING", "READY"), cutoff, page("assignedAt"));
            for (Order candidate : candidates) {
                if (!withinBudget(started)) return;
                try {
                    if (orderService.acceptUnrespondedOrder(candidate.getId(), candidate.getDriverId(), cutoff))
                        log.info("Unresponded assignment acceptance requested: orderId={}", candidate.getId());
                } catch (Exception failure) {
                    log.warn("Assignment acceptance deferred: orderId={}, failure={}", candidate.getId(), failure.getClass().getSimpleName());
                }
            }
        } catch (Exception failure) {
            log.warn("Assignment timeout scan deferred: failure={}", failure.getClass().getSimpleName());
        }
    }
}
