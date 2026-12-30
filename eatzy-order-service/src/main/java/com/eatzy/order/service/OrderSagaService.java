package com.eatzy.order.service;

import com.eatzy.common.event.OrderCreatedEvent;
import com.eatzy.common.event.OrderStatusChangedEvent;
import com.eatzy.order.designpattern.adapter.AuthServiceClient;
import com.eatzy.order.designpattern.adapter.SagaPaymentClient;
import com.eatzy.order.designpattern.adapter.StockServiceClient;
import com.eatzy.order.designpattern.state.OrderStateMachine;
import com.eatzy.order.domain.Order;
import com.eatzy.order.domain.OrderOperation;
import com.eatzy.order.kafka.OrderEventProducer;
import com.eatzy.order.repository.OrderOperationRepository;
import com.eatzy.order.repository.OrderRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

/**
 * Durable orchestration: local intent -> idempotent participant -> local result/outbox. No network
 * call is made inside the orchestration's database transaction.
 */
@Service
public class OrderSagaService {
    private final OrderRepository orders;
    private final OrderOperationRepository operations;
    private final SagaPaymentClient payment;
    private final AuthServiceClient auth;
    private final StockServiceClient stock;
    private final OrderEventProducer events;
    private final OrderEarningsSummaryService earnings;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(OrderSagaService.class);

    public OrderSagaService(
            OrderRepository orders,
            OrderOperationRepository operations,
            SagaPaymentClient payment,
            AuthServiceClient auth,
            OrderEventProducer events,
            OrderEarningsSummaryService earnings,
            StockServiceClient stock,
            ObjectMapper json,
            PlatformTransactionManager manager) {
        this.orders = orders;
        this.operations = operations;
        this.payment = payment;
        this.auth = auth;
        this.events = events;
        this.earnings = earnings;
        this.json = json;
        this.stock = stock;
        this.tx = new TransactionTemplate(manager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Long create(Order candidate, String ip) {
        try {
            return tx.execute(
                    status -> {
                        var old =
                                orders.findByCustomerIdAndRequestKey(
                                        candidate.getCustomerId(), candidate.getRequestKey());
                        if (old.isPresent())
                            return replay(old.get(), candidate.getRequestFingerprint());
                        candidate.setPaymentStatus("PROCESSING");
                        candidate.setWorkflowStatus("INITIATE_PENDING");
                        Order saved = orders.saveAndFlush(candidate);
                        enqueue(saved, "INITIATE", null, ip);
                        return saved.getId();
                    });
        } catch (DataIntegrityViolationException concurrentRequest) {
            return tx.execute(
                    status ->
                            orders.findByCustomerIdAndRequestKey(
                                            candidate.getCustomerId(), candidate.getRequestKey())
                                    .map(old -> replay(old, candidate.getRequestFingerprint()))
                                    .orElseThrow(() -> concurrentRequest));
        }
    }

    public Optional<Long> existing(Long customer, String key, String fingerprint) {
        return tx.execute(
                status ->
                        orders.findByCustomerIdAndRequestKey(customer, key)
                                .map(o -> replay(o, fingerprint)));
    }

    private Long replay(Order order, String fingerprint) {
        if (!Objects.equals(order.getRequestFingerprint(), fingerprint))
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Idempotency key was used for a different order");
        return order.getId();
    }

    public String submit(Long id, String action, Long driver, String reason) {
        return submit(id, action, driver, reason, null);
    }

    public String submitExpiredCancellation(Long id, OrderTimeout timeout, Instant cutoff, String reason) {
        Objects.requireNonNull(timeout, "Timeout rule required");
        Objects.requireNonNull(cutoff, "Timeout cutoff required");
        return submit(id, "CANCEL", null, reason, order -> timeout.matches(order, cutoff));
    }

    public String submitUnrespondedAcceptance(Long id, Long driver, Instant cutoff) {
        return submitUnanswered(id, "ACCEPT_DRIVER", driver, cutoff);
    }

    /** The driver let the offer run out: the order goes back to the search and the driver goes offline. */
    public String submitUnrespondedRelease(Long id, Long driver, Instant cutoff) {
        return submitUnanswered(id, "TIMEOUT_DRIVER", driver, cutoff);
    }

    private String submitUnanswered(Long id, String action, Long driver, Instant cutoff) {
        Objects.requireNonNull(cutoff, "Assignment cutoff required");
        return submit(id, action, driver, null, order ->
                driver != null && driver > 0 && ("PREPARING".equals(order.getOrderStatus()) || "READY".equals(order.getOrderStatus()))
                        && Objects.equals(driver, order.getDriverId()) && order.getAssignedAt() != null
                        && order.getAssignedAt().isBefore(cutoff));
    }

    private String submit(Long id, String action, Long driver, String reason, java.util.function.Predicate<Order> expected) {
        String effectiveAction = "CANCEL_CUSTOMER".equals(action) ? "CANCEL" : action;
        return tx.execute(
                status -> {
                    Order order =
                            orders.findForUpdate(id)
                                    .orElseThrow(
                                            () ->
                                                    new ResponseStatusException(
                                                            HttpStatus.NOT_FOUND));
                    if (expected != null && !expected.test(order)) return null;
                    if (order.getRequestKey() == null)
                        conflict(
                                "Historical orders require payment reconciliation before Saga"
                                    + " operations; do not infer earlier charges");
                    String key = key(id, effectiveAction, driver);
                    if (operations.existsById(key)) return key;
                    if ("CANCEL".equals(effectiveAction)) {
                        if ("CANCEL_CUSTOMER".equals(action)
                                && !Set.of("PENDING", "PREPARING").contains(order.getOrderStatus()))
                            conflict(
                                    "Customer cancellation is limited to pending or preparing"
                                        + " orders");
                        // Only the timeout rule may cancel finished food, when no driver was found.
                        boolean readyWithoutDriver =
                                expected != null
                                        && "READY".equals(order.getOrderStatus())
                                        && order.getDriverId() == null;
                        if (!readyWithoutDriver
                                && !Set.of("PENDING", "PREPARING", "DRIVER_ASSIGNED")
                                        .contains(order.getOrderStatus()))
                            conflict("Order cannot be cancelled in this state");
                        order.setCancellationReason(reason);
                        OrderStatusEvents.cancelled(
                                order,
                                "CANCEL_CUSTOMER".equals(action)
                                        ? "CUSTOMER"
                                        : expected != null ? "SYSTEM" : "RESTAURANT");
                        order.setOrderStatus("REJECTED");
                    } else {
                        requireActive(order);
                        switch (action) {
                            case "RESERVE_DRIVER" -> {
                                if (!Set.of("PREPARING", "READY").contains(order.getOrderStatus())
                                        || order.getDriverId() != null)
                                    conflict("Order is not awaiting a driver");
                                order.setDriverId(Objects.requireNonNull(driver));
                            }
                            case "ACCEPT_DRIVER" -> {
                                requireDriver(order, driver);
                                if (order.getAssignedAt() == null
                                        || !Set.of("PREPARING", "READY")
                                                .contains(order.getOrderStatus()))
                                    conflict("Order is not awaiting driver acceptance");
                            }
                            case "RELEASE_DRIVER", "TIMEOUT_DRIVER" -> {
                                requireDriver(order, driver);
                                if (order.getAssignedAt() == null)
                                    conflict(
                                            "An accepted delivery cannot be rejected through this"
                                                + " endpoint");
                            }
                            case "DELIVER" -> {
                                requireDriver(order, driver);
                                if (!"ARRIVED".equals(order.getOrderStatus()))
                                    conflict("Order has not arrived");
                            }
                            default -> throw new IllegalArgumentException(
                                    "Unsupported order operation");
                        }
                    }
                    enqueue(order, effectiveAction, driver, null);
                    return order.getActiveOperation();
                });
    }

    public static void requireActive(Order order) {
        if (order.getWorkflowStatus() != null && !"ACTIVE".equals(order.getWorkflowStatus()))
            conflict("Order operation is still being processed");
    }

    private static void requireDriver(Order order, Long driver) {
        if (driver == null || !driver.equals(order.getDriverId()))
            conflict("Order is not assigned to this driver");
    }

    private static void conflict(String message) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static String key(Long id, String action, Long driver) {
        return "order:"
                + id
                + ":"
                + action.toLowerCase(Locale.ROOT)
                + (driver == null ? "" : ":driver:" + driver);
    }

    private void enqueue(Order order, String action, Long driver, String ip) {
        String key = key(order.getId(), action, driver);
        OrderOperation operation = new OrderOperation();
        operation.setId(key);
        operation.setOrderId(order.getId());
        operation.setAction(action);
        Map<String, Object> command = new LinkedHashMap<>();
        command.put("orderId", order.getId());
        command.put("customerId", order.getCustomerId());
        command.put("driverId", driver != null ? driver : order.getDriverId());
        command.put("restaurantId", order.getRestaurantId());
        command.put("restaurantOwnerId", order.getRestaurantOwnerId());
        command.put("amount", order.getTotalAmount());
        command.put("method", order.getPaymentMethod());
        command.put("driverEarning", order.getDriverEarningSnapshot());
        command.put("restaurantEarning", order.getRestaurantEarningSnapshot());
        command.put("subtotal", order.getSubtotal());
        command.put("deliveryFee", order.getDeliveryFee());
        command.put("discountAmount", order.getDiscountAmount());
        command.put("voucherIds", order.getVoucherIds());
        command.put("ipAddress", ip);
        command.put("action", action);
        command.put(
                "stockItems",
                order.getOrderItems() == null
                        ? List.of()
                        : order.getOrderItems().stream()
                                .map(
                                        item ->
                                                Map.of(
                                                        "dishId",
                                                        item.getDishId(),
                                                        "quantity",
                                                        item.getQuantity(),
                                                        "menuOptionIds",
                                                        item.getOrderItemOptions() == null
                                                                ? List.of()
                                                                : item
                                                                        .getOrderItemOptions()
                                                                        .stream()
                                                                        .map(
                                                                                option ->
                                                                                        option
                                                                                                .getMenuOptionId())
                                                                        .toList()))
                                .toList());
        try {
            operation.setPayload(json.writeValueAsString(command));
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialize order command", e);
        }
        operations.save(operation);
        order.setWorkflowStatus(action + "_PENDING");
        order.setActiveOperation(key);
    }

    @Scheduled(fixedDelayString = "${eatzy.saga.delay-ms:1000}")
    public void resumeDue() {
        for (String id : operations.findDue(Instant.now(), PageRequest.of(0, 20))) run(id);
    }

    public void runForOrder(Long id) {
        Optional<String> command =
                tx.execute(status -> orders.findById(id).map(Order::getActiveOperation));
        command.ifPresent(this::run);
    }

    public void run(String id) {
        OrderOperation claim =
                tx.execute(
                        status -> {
                            OrderOperation op = operations.findForUpdate(id).orElse(null);
                            if (op == null
                                    || !Set.of("READY", "WAITING", "PROCESSING")
                                            .contains(op.getState())
                                    || op.getNextAttemptAt().isAfter(Instant.now())) return null;
                            op.setAttempts(op.getAttempts() + 1);
                            op.setState("PROCESSING");
                            op.setNextAttemptAt(Instant.now().plusSeconds(120));
                            return op;
                        });
        if (claim == null) return;
        try {
            Map<String, Object> command =
                    json.readValue(claim.getPayload(), new TypeReference<>() {});
            Map<String, Object> result;
            Long driver =
                    command.get("driverId") == null
                            ? null
                            : ((Number) command.get("driverId")).longValue();
            switch (claim.getAction()) {
                case "RESERVE_DRIVER" -> result =
                        Map.of(
                                "success",
                                Boolean.TRUE.equals(
                                        auth.reserveDriver(driver, claim.getOrderId())));
                case "RELEASE_DRIVER" -> {
                    auth.releaseDriver(driver, claim.getOrderId());
                    result = Map.of("success", true);
                }
                case "TIMEOUT_DRIVER" -> {
                    auth.releaseDriver(driver, claim.getOrderId(), true);
                    result = Map.of("success", true);
                }
                case "ACCEPT_DRIVER" -> {
                    if ("COD".equals(command.get("method"))) {
                        command.put("action", "COD_COLLECT");
                        result = payment.execute(claim.getId(), paymentCommand(command));
                    } else result = Map.of("success", true);
                }
                case "DELIVER" -> {
                    result = stock.consume(claim.getOrderId());
                    if (Boolean.TRUE.equals(result.get("success"))) {
                        command.put("action", "SETTLE");
                        result = payment.execute(claim.getId(), paymentCommand(command));
                        if (Boolean.TRUE.equals(result.get("success")))
                            auth.completeDriverTrip(driver, claim.getOrderId());
                    }
                }
                default -> {
                    if ("INITIATE".equals(claim.getAction())) {
                        result =
                                stock.reserve(
                                        claim.getOrderId(),
                                        Map.of(
                                                "restaurantId",
                                                command.get("restaurantId"),
                                                "items",
                                                command.getOrDefault("stockItems", List.of()),
                                                "subtotal",
                                                command.get("subtotal")));
                        if (!Boolean.TRUE.equals(result.get("success"))) {
                            finish(claim, result);
                            return;
                        }
                    }
                    result = payment.execute(claim.getId(), paymentCommand(command));
                    if ("INITIATE".equals(claim.getAction())
                            && "WAITING_PAYMENT".equals(result.get("status")))
                        result = payment.state(claim.getOrderId());
                    if ("CANCEL".equals(claim.getAction())
                            && Boolean.TRUE.equals(result.get("success"))) {
                        Map<String, Object> released = stock.release(claim.getOrderId());
                        if (!Boolean.TRUE.equals(released.get("success"))) result = released;
                        else if (driver != null) auth.releaseDriver(driver, claim.getOrderId());
                    }
                }
            }
            if (result == null || !(result.get("success") instanceof Boolean))
                throw new IllegalStateException("Invalid participant response");
            finish(claim, result);
        } catch (Exception failure) {
            tx.executeWithoutResult(
                    status -> {
                        OrderOperation op = operations.findForUpdate(id).orElseThrow();
                        if (op.getAttempts() != claim.getAttempts()
                                || !"PROCESSING".equals(op.getState())) return;
                        op.setState("READY");
                        op.setNextAttemptAt(
                                Instant.now()
                                        .plusSeconds(
                                                Math.min(
                                                        300, 1L << Math.min(op.getAttempts(), 8))));
                        op.setLastError(failure.getClass().getSimpleName());
                    });
            log.warn(
                    "Saga operation pending: id={}, attempt={}, cause={}",
                    id,
                    claim.getAttempts(),
                    failure.getClass().getSimpleName());
        }
    }

    private Map<String, Object> paymentCommand(Map<String, Object> command) {
        Map<String, Object> copy = new LinkedHashMap<>(command);
        copy.remove("stockItems");
        return copy;
    }

    private Long command(OrderOperation operation, String field) {
        try {
            var value = json.readTree(operation.getPayload()).path(field);
            return value.isNumber() ? value.longValue() : null;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Cannot read order command", e);
        }
    }

    private void finish(OrderOperation claim, Map<String, Object> result) {
        tx.executeWithoutResult(
                status -> {
                    Order order = orders.findForUpdate(claim.getOrderId()).orElseThrow();
                    OrderOperation op = operations.findForUpdate(claim.getId()).orElseThrow();
                    if (op.getAttempts() != claim.getAttempts()
                            || !"PROCESSING".equals(op.getState())) return;
                    if (!Objects.equals(order.getActiveOperation(), op.getId())) {
                        // Cancellation superseded this operation; its participant
                        // tombstone/reversal owns compensation.
                        op.setState("SUPERSEDED");
                        return;
                    }
                    if (!Boolean.TRUE.equals(result.get("success"))) {
                        op.setState("FAILED");
                        op.setLastError("Participant rejected operation");
                        if ("INITIATE".equals(op.getAction())) {
                            order.setOrderStatus("REJECTED");
                            order.setCancellationReason("Payment could not be completed");
                            OrderStatusEvents.cancelled(order, "SYSTEM");
                            enqueue(order, "CANCEL", null, null);
                        } else if ("RESERVE_DRIVER".equals(op.getAction())) {
                            order.setDriverId(null);
                            order.setAssignedAt(null);
                            order.setWorkflowStatus("ACTIVE");
                            order.setActiveOperation(null);
                        } else {
                            order.setWorkflowStatus("REQUIRES_REVIEW");
                        }
                        return;
                    }
                    String previous = order.getOrderStatus();
                    switch (op.getAction()) {
                        case "INITIATE" -> {
                            String paymentStatus =
                                    Objects.toString(result.get("status"), "PROCESSING");
                            order.setPaymentUrl((String) result.get("paymentUrl"));
                            if ("WAITING_PAYMENT".equals(paymentStatus)) {
                                order.setPaymentStatus("UNPAID");
                                order.setWorkflowStatus("WAITING_PAYMENT");
                                op.setState("WAITING");
                                op.setNextAttemptAt(Instant.now().plusSeconds(10));
                                return;
                            }
                            if (!Set.of("PAID", "UNPAID").contains(paymentStatus)) {
                                order.setOrderStatus("REJECTED");
                                order.setCancellationReason("Payment was cancelled");
                                OrderStatusEvents.cancelled(order, "SYSTEM");
                                op.setState("COMPLETED");
                                enqueue(order, "CANCEL", null, null);
                                return;
                            }
                            order.setPaymentStatus(paymentStatus);
                            var created =
                                    new OrderCreatedEvent(
                                            order.getId(),
                                            order.getCustomerId(),
                                            order.getRestaurantId(),
                                            order.getTotalAmount(),
                                            order.getOrderStatus());
                            created.setPaidOnline(
                                    OrderTimeout.PAID_FIRST.contains(order.getPaymentMethod()));
                            events.publishOrderCreated(created);
                            events.publishTrackPlaceOrder(
                                    order.getCustomerId(), order.getRestaurantId());
                        }
                        case "CANCEL" -> {
                            order.setPaymentStatus(
                                    Objects.toString(result.get("status"), "CANCELLED"));
                            order.setAssignedAt(null);
                            order.setWorkflowStatus("CANCELLED");
                        }
                        case "RESERVE_DRIVER" -> order.setAssignedAt(Instant.now());
                        case "RELEASE_DRIVER", "TIMEOUT_DRIVER" -> {
                            order.setDriverId(null);
                            order.setAssignedAt(null);
                        }
                        case "ACCEPT_DRIVER" -> {
                            if (!"READY".equals(order.getOrderStatus())) {
                                try {
                                    OrderStateMachine.transition(
                                            order.getOrderStatus(), "DRIVER_ASSIGNED");
                                } catch (Exception e) {
                                    throw new IllegalStateException(e);
                                }
                                order.setOrderStatus("DRIVER_ASSIGNED");
                            }
                            order.setAssignedAt(null);
                        }
                        case "DELIVER" -> {
                            try {
                                OrderStateMachine.transition(order.getOrderStatus(), "DELIVERED");
                            } catch (Exception e) {
                                throw new IllegalStateException(e);
                            }
                            order.setOrderStatus("DELIVERED");
                            order.setDeliveredAt(Instant.now());
                            order.setPaymentStatus("PAID");
                            order.setWorkflowStatus("COMPLETED");
                            try {
                                earnings.createEarningsSummary(order.getId());
                            } catch (Exception e) {
                                throw new IllegalStateException(
                                        "Earnings could not be recorded", e);
                            }
                        }
                        default -> throw new IllegalStateException("Unknown saga action");
                    }
                    if (!Set.of("CANCEL", "DELIVER").contains(op.getAction()))
                        order.setWorkflowStatus("ACTIVE");
                    order.setActiveOperation(null);
                    op.setState("COMPLETED");
                    op.setLastError(null);
                    // CANCEL đổi trạng thái ngay khi nhận lệnh; các bước khác chỉ phát khi trạng thái đổi.
                    if ("CANCEL".equals(op.getAction())
                            || !Objects.equals(previous, order.getOrderStatus()))
                        events.publishOrderStatusEvent(
                                OrderStatusEvents.record(
                                        order, "CANCEL".equals(op.getAction()) ? null : previous));
                    boolean isTimeout = "TIMEOUT_DRIVER".equals(op.getAction());
                    if (!"INITIATE".equals(op.getAction())) {
                        var changed =
                                new OrderStatusChangedEvent(
                                        order.getId(),
                                        previous,
                                        order.getOrderStatus(),
                                        order.getCustomerId(),
                                        order.getRestaurantId(),
                                        // The driver who lost the offer has to hear about it too
                                        isTimeout ? command(claim, "driverId") : order.getDriverId(),
                                        isTimeout
                                                ? "The driver did not answer. We are looking for another one"
                                                : "Order operation completed");
                        changed.setAction(op.getAction());
                        events.publishOrderStatusChanged(changed);
                    }
                });
    }
}
