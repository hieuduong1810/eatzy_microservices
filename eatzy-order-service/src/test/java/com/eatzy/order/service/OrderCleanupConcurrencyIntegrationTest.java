package com.eatzy.order.service;

import com.eatzy.order.designpattern.adapter.*;
import com.eatzy.order.domain.Order;
import com.eatzy.order.mapper.OrderMapper;
import com.eatzy.order.repository.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.aop.framework.Advised;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Committed SQL state and Saga/outbox; participant transports remain explicit test doubles. */
@SpringJUnitConfig(OrderTransactionIntegrationTest.Config.class)
class OrderCleanupConcurrencyIntegrationTest {
    @Autowired OrderRepository orders;
    @Autowired OrderOperationRepository operations;
    @Autowired OrderOutboxRepository outbox;
    @Autowired OrderService service;
    @Autowired OrderCleanupService cleanup;
    @Autowired SagaPaymentClient payment;
    @Autowired StockServiceClient stock;
    @Autowired AuthServiceClient auth;
    @Autowired OrderMapper mapper;
    @Autowired OrderSagaService saga;
    @Autowired OrderTimeouts timeouts;
    @BeforeEach void resetData() {
        outbox.deleteAll(); operations.deleteAll(); orders.deleteAll(); reset(payment, stock, auth, mapper);
        when(stock.release(anyLong())).thenReturn(Map.of("success", true, "state", "RELEASED"));
        when(payment.execute(anyString(), anyMap())).thenAnswer(call -> Map.of("success", true,
                "status", "COD_COLLECT".equals(((Map<?, ?>) call.getArgument(1)).get("action")) ? "COD_COLLECTED" : "CANCELLED"));
    }
    @AfterEach void clearData() { outbox.deleteAll(); operations.deleteAll(); orders.deleteAll(); }
    Order order(String state) {
        return orders.saveAndFlush(Order.builder().customerId(1L).restaurantId(2L).restaurantOwnerId(3L)
                .requestKey("cleanup-synthetic-" + UUID.randomUUID()).orderStatus(state).workflowStatus("ACTIVE")
                .paymentMethod("COD").paymentStatus("UNPAID").createdAt(Instant.now().minusSeconds(7200))
                .preparingAt("PREPARING".equals(state) ? Instant.now().minusSeconds(7200) : null)
                .subtotal(new BigDecimal("100")).deliveryFee(new BigDecimal("10")).discountAmount(BigDecimal.ZERO)
                .totalAmount(new BigDecimal("110")).driverEarningSnapshot(new BigDecimal("8"))
                .restaurantEarningSnapshot(new BigDecimal("80")).voucherIds(new ArrayList<>()).orderItems(new ArrayList<>()).build());
    }
    void afterSelection(String query, Runnable change, Runnable job) {
        var repository = (Advised) orders;
        MethodInterceptor hook = call -> {
            Object result = call.proceed();
            if (call.getMethod().getName().contains(query)) change.run();
            return result;
        };
        repository.addAdvice(0, hook);
        try { job.run(); } finally { repository.removeAdvice(hook); }
    }
    @Test void restaurantResponseAfterSelectionMustNotBeCancelledByAnOldPendingSnapshot() {
        var o = order("PENDING");
        afterSelection("CreatedAtBefore", () -> {
            var current = orders.findById(o.getId()).orElseThrow(); current.setOrderStatus("PREPARING");
            current.setPreparingAt(Instant.now()); orders.saveAndFlush(current);
        }, cleanup::autoCancelStaleOrders);
        assertThat(orders.findById(o.getId()).orElseThrow().getOrderStatus()).isEqualTo("PREPARING");
        assertThat(operations.count()).isZero(); verifyNoInteractions(payment);
    }
    @Test void newlyAssignedDriverMustNotBeCancelledByAnOldNoDriverSnapshot() {
        var o = order("PREPARING");
        afterSelection("PreparingAtBefore", () -> {
            var current = orders.findById(o.getId()).orElseThrow(); current.setDriverId(7L);
            current.setAssignedAt(Instant.now()); orders.saveAndFlush(current);
        }, cleanup::autoCancelStaleOrders);
        var current = orders.findById(o.getId()).orElseThrow();
        assertThat(current.getOrderStatus()).isEqualTo("PREPARING"); assertThat(current.getDriverId()).isEqualTo(7L);
        assertThat(operations.count()).isZero(); verifyNoInteractions(payment);
    }
    @Test void refreshedAssignmentMustNotBeAutoAcceptedBeforeItsNewDeadline() {
        var o = order("PREPARING"); o.setDriverId(7L); o.setAssignedAt(Instant.now().minusSeconds(60)); orders.saveAndFlush(o);
        afterSelection("AssignedAtBefore", () -> {
            var current = orders.findById(o.getId()).orElseThrow(); current.setAssignedAt(Instant.now()); orders.saveAndFlush(current);
        }, cleanup::settleUnansweredOffers);
        assertThat(operations.count()).isZero(); verifyNoInteractions(payment);
        assertThat(orders.findById(o.getId()).orElseThrow().getAssignedAt()).isNotNull();
    }
    @Test void anUnansweredOfferIsAcceptedWhenTheDriverLeavesAutoAcceptOn() {
        var o = order("PREPARING"); o.setDriverId(7L); o.setAssignedAt(Instant.now().minusSeconds(60)); orders.saveAndFlush(o);
        when(auth.getDriverProfileByUserId(7L)).thenReturn(Map.of("autoAccept", true));
        cleanup.settleUnansweredOffers();
        var current = orders.findById(o.getId()).orElseThrow();
        assertThat(current.getOrderStatus()).isEqualTo("DRIVER_ASSIGNED"); assertThat(current.getDriverId()).isEqualTo(7L);
        verify(auth, never()).releaseDriver(anyLong(), anyLong(), anyBoolean());
    }
    @Test void anUnansweredOfferGoesBackToTheSearchWhenAutoAcceptIsOff() {
        var o = order("PREPARING"); o.setDriverId(7L); o.setAssignedAt(Instant.now().minusSeconds(60)); orders.saveAndFlush(o);
        when(auth.getDriverProfileByUserId(7L)).thenReturn(Map.of("autoAccept", false));
        cleanup.settleUnansweredOffers();
        var current = orders.findById(o.getId()).orElseThrow();
        assertThat(current.getOrderStatus()).isEqualTo("PREPARING"); assertThat(current.getWorkflowStatus()).isEqualTo("ACTIVE");
        assertThat(current.getDriverId()).isNull(); assertThat(current.getAssignedAt()).isNull();
        verify(auth, times(1)).releaseDriver(7L, o.getId(), true); verifyNoInteractions(payment);
        // The driver who missed it still hears about it
        assertThat(outbox.findAll()).singleElement().satisfies(e -> assertThat(e.getPayload()).contains("\"driverId\":7"));
        cleanup.settleUnansweredOffers();
        verify(auth, times(1)).releaseDriver(anyLong(), anyLong(), anyBoolean());
    }
    @Test void anOfferIsKeptWhileTheDriversSettingCannotBeRead() {
        var o = order("PREPARING"); o.setDriverId(7L); o.setAssignedAt(Instant.now().minusSeconds(60)); orders.saveAndFlush(o);
        when(auth.getDriverProfileByUserId(7L)).thenThrow(new IllegalStateException("synthetic outage"));
        cleanup.settleUnansweredOffers();
        assertThat(orders.findById(o.getId()).orElseThrow().getDriverId()).isEqualTo(7L); assertThat(operations.count()).isZero();
    }
    @Test void oneRuntimeFailureMustNotStarveTheRestOfThePendingBatch() {
        var failed = order("PENDING"); var next = order("PENDING");
        var proxy = (Advised) service;
        MethodInterceptor failure = call -> {
            if (call.getMethod().getName().startsWith("cancel") && failed.getId().equals(call.getArguments()[0]))
                throw new IllegalStateException("synthetic transient failure");
            return call.proceed();
        };
        proxy.addAdvice(0, failure);
        try { cleanup.autoCancelStaleOrders(); } finally { proxy.removeAdvice(failure); }
        assertThat(orders.findById(failed.getId()).orElseThrow().getOrderStatus()).isEqualTo("PENDING");
        assertThat(orders.findById(next.getId()).orElseThrow().getOrderStatus()).isEqualTo("REJECTED");
        assertThat(operations.count()).isOne();
    }
    @Test void twoWorkersStageOneCancellationAndOneExternalEffect() throws Exception {
        var o = order("PENDING"); var gate = new CyclicBarrier(2); var repository = (Advised) orders;
        MethodInterceptor barrier = call -> {
            Object result = call.proceed();
            if (call.getMethod().getName().contains("CreatedAtBefore")) gate.await(10, TimeUnit.SECONDS);
            return result;
        };
        repository.addAdvice(0, barrier);
        var second = new OrderCleanupService(orders, service, timeouts);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(cleanup::autoCancelStaleOrders); var b = pool.submit(second::autoCancelStaleOrders);
            a.get(30, TimeUnit.SECONDS); b.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
            try { if (!pool.awaitTermination(15, TimeUnit.SECONDS)) throw new IllegalStateException("Fixture workers did not stop"); }
            finally { repository.removeAdvice(barrier); }
        }
        assertThat(orders.findById(o.getId()).orElseThrow().getOrderStatus()).isEqualTo("REJECTED");
        assertThat(operations.count()).isOne(); assertThat(outbox.findAll()).extracting(e -> e.getTopic()).containsExactlyInAnyOrder("order-events", "order_status_events_topic");
        verify(payment, times(1)).execute(anyString(), anyMap()); verify(stock, times(1)).release(o.getId());
    }
    @Test void finishedFoodWithoutADriverIsCancelledAndItsStockReturned() {
        var o = order("PREPARING"); o.setOrderStatus("READY"); orders.saveAndFlush(o);
        cleanup.autoCancelStaleOrders();
        assertThat(orders.findById(o.getId()).orElseThrow().getOrderStatus()).isEqualTo("REJECTED");
        assertThat(operations.count()).isOne(); verify(stock, times(1)).release(o.getId());
    }
    @Test void finishedFoodWithADriverOrStillInTimeIsKept() {
        var taken = order("PREPARING"); taken.setOrderStatus("READY"); taken.setDriverId(7L); orders.saveAndFlush(taken);
        var recent = order("PREPARING"); recent.setOrderStatus("READY"); recent.setPreparingAt(Instant.now().minusSeconds(60)); orders.saveAndFlush(recent);
        cleanup.autoCancelStaleOrders();
        assertThat(orders.findAll()).extracting(Order::getOrderStatus).containsOnly("READY");
        assertThat(operations.count()).isZero(); verifyNoInteractions(payment);
    }
    @Test void theRestaurantStillCannotCancelFinishedFood() {
        var o = order("PREPARING"); o.setOrderStatus("READY"); orders.saveAndFlush(o);
        assertThatThrownBy(() -> saga.submit(o.getId(), "CANCEL", null, "too late")).hasMessageContaining("409");
    }
    @Test void theWaitingTimesComeFromTheConfigurationTable() {
        var o = order("PREPARING"); o.setPreparingAt(Instant.now().minusSeconds(40 * 60)); orders.saveAndFlush(o);
        new OrderCleanupService(orders, service, new OrderTimeouts(key -> Map.of("configValue", "45"), 15, 30, 30)).autoCancelStaleOrders();
        assertThat(orders.findById(o.getId()).orElseThrow().getOrderStatus()).isEqualTo("PREPARING");
        new OrderCleanupService(orders, service, new OrderTimeouts(key -> Map.of("configValue", "35"), 15, 30, 30)).autoCancelStaleOrders();
        assertThat(orders.findById(o.getId()).orElseThrow().getOrderStatus()).isEqualTo("REJECTED");
    }
    @Test void paymentConfirmedAfterSelectionMustNotBeCancelledAsUnpaid() {
        var o = order("PENDING"); o.setPaymentMethod("VNPAY"); orders.saveAndFlush(o);
        afterSelection("CreatedAtBefore", () -> {
            var current = orders.findById(o.getId()).orElseThrow(); current.setPaymentStatus("PAID"); orders.saveAndFlush(current);
        }, cleanup::cleanupUnpaidOrders);
        var current = orders.findById(o.getId()).orElseThrow();
        assertThat(current.getPaymentStatus()).isEqualTo("PAID"); assertThat(current.getOrderStatus()).isEqualTo("PENDING");
        assertThat(operations.count()).isZero(); verifyNoInteractions(payment);
    }
    @Test void unpaidTransferExpiresLikeEveryOnlinePayment() {
        var o = order("PENDING"); o.setPaymentMethod("SEPAY"); orders.saveAndFlush(o);
        cleanup.cleanupUnpaidOrders();
        assertThat(orders.findById(o.getId()).orElseThrow().getOrderStatus()).isEqualTo("REJECTED");
    }
    @Test void theTimeToPayDoesNotCountAgainstTheRestaurant() {
        var o = order("PENDING"); o.setPaymentMethod("SEPAY"); o.setPaymentStatus("PAID");
        o.setCreatedAt(Instant.now().minusSeconds(20 * 60)); orders.saveAndFlush(o);
        cleanup.autoCancelStaleOrders();
        assertThat(orders.findById(o.getId()).orElseThrow().getOrderStatus()).isEqualTo("PENDING");
        o = orders.findById(o.getId()).orElseThrow(); o.setCreatedAt(Instant.now().minusSeconds(31 * 60)); orders.saveAndFlush(o);
        cleanup.autoCancelStaleOrders();
        assertThat(orders.findById(o.getId()).orElseThrow().getOrderStatus()).isEqualTo("REJECTED");
    }
    @Test void refreshedPreparingTimeMustNotBeCancelledUsingTheOldSearchDeadline() {
        var o = order("PREPARING");
        afterSelection("PreparingAtBefore", () -> {
            var current = orders.findById(o.getId()).orElseThrow(); current.setPreparingAt(Instant.now()); orders.saveAndFlush(current);
        }, cleanup::autoCancelStaleOrders);
        assertThat(orders.findById(o.getId()).orElseThrow().getOrderStatus()).isEqualTo("PREPARING");
        assertThat(operations.count()).isZero(); verifyNoInteractions(payment);
    }
    @Test void cutoffIsStrictAndDoesNotExpireAnOrderAtTheExactBoundary() {
        var o = order("PENDING");
        // MariaDB stores microseconds; use the persisted instant rather than the pre-save nanoseconds.
        Instant persisted = orders.findById(o.getId()).orElseThrow().getCreatedAt();
        assertThat(service.cancelExpiredOrder(o.getId(), OrderTimeout.RESTAURANT_RESPONSE, persisted, "boundary")).isFalse();
        assertThat(operations.count()).isZero(); verifyNoInteractions(payment);
    }
    @Test void monotonicBudgetStopsBetweenOrdersAndTheNextTickContinues() {
        var first = order("PENDING"); var second = order("PENDING");
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var limited = new OrderCleanupService(orders, service, timeouts,
                () -> calls.getAndIncrement() < 2 ? 0 : TimeUnit.SECONDS.toNanos(31));
        limited.autoCancelStaleOrders();
        assertThat(orders.findById(first.getId()).orElseThrow().getOrderStatus()).isEqualTo("REJECTED");
        assertThat(orders.findById(second.getId()).orElseThrow().getOrderStatus()).isEqualTo("PENDING");
        assertThat(operations.count()).isOne();
        cleanup.autoCancelStaleOrders();
        assertThat(orders.findById(second.getId()).orElseThrow().getOrderStatus()).isEqualTo("REJECTED");
        assertThat(operations.count()).isEqualTo(2);
    }
    @Test void historicalRowsWithoutSagaIdentityDoNotBlockTheFirstHundredCandidates() {
        var historical = new ArrayList<Order>();
        for (int i = 0; i < 101; i++) historical.add(Order.builder().customerId(1L).restaurantId(2L)
                .orderStatus("PENDING").paymentMethod("COD").paymentStatus("UNPAID")
                .createdAt(Instant.now().minusSeconds(10000)).build());
        orders.saveAllAndFlush(historical);
        var fresh = order("PENDING"); cleanup.autoCancelStaleOrders();
        assertThat(orders.findByOrderStatus("PENDING")).hasSize(101);
        assertThat(orders.findById(fresh.getId()).orElseThrow().getOrderStatus()).isEqualTo("REJECTED");
        assertThat(operations.count()).isOne();
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"before-commit", "after-commit"})
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_MARIADB", matches = "true")
    @Timeout(40)
    void killedClaimJvmPreservesTheCleanupIntentAndRecoveryUsesOneEffect(String phase) throws Exception {
        var o = order("PENDING");
        // Pause the scheduler after real SQL intent staging; the child then exercises the SQL lease kill points.
        var gated = mock(OrderSagaService.class, org.mockito.AdditionalAnswers.delegatesTo(saga));
        doNothing().when(gated).run(anyString());
        Object target = org.springframework.test.util.AopTestUtils.getUltimateTargetObject(service);
        ReflectionTestUtils.setField(target, "saga", gated);
        try { cleanup.autoCancelStaleOrders(); } finally { ReflectionTestUtils.setField(target, "saga", saga); }
        verifyNoInteractions(payment);
        String key = "order:" + o.getId() + ":cancel";
        assertThat(operations.findById(key).orElseThrow().getState()).isEqualTo("READY");
        java.nio.file.Path directory = java.nio.file.Path.of("build", "review").toAbsolutePath();
        java.nio.file.Files.createDirectories(directory);
        var marker = directory.resolve("cleanup-child-" + UUID.randomUUID() + ".ready");
        var output = directory.resolve(marker.getFileName() + ".log");
        String javaExecutable = java.nio.file.Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
        String classpath = String.join(System.getProperty("path.separator"), location(CleanupClaimCrashFixture.class),
                location(Class.forName("org.mariadb.jdbc.Driver")), location(org.slf4j.LoggerFactory.class));
        Process child = new ProcessBuilder(javaExecutable, "-Xmx64m", "-cp", classpath, CleanupClaimCrashFixture.class.getName(),
                marker.toString(), key, phase).directory(java.nio.file.Path.of(System.getProperty("user.dir")).toFile())
                .redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (!java.nio.file.Files.exists(marker) && child.isAlive() && System.nanoTime() < deadline) Thread.sleep(50);
            assertThat(java.nio.file.Files.exists(marker)).as("Child reached SQL claim kill point; inspect %s", output).isTrue();
            assertThat(java.nio.file.Files.readString(marker)).isEqualTo(phase);
            child.destroyForcibly(); assertThat(child.waitFor(10, TimeUnit.SECONDS)).isTrue();
            assertThat(operations.findById(key).orElseThrow().getState()).isEqualTo(phase.equals("after-commit") ? "PROCESSING" : "READY");
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            do {
                saga.resumeDue();
                if (operations.findById(key).orElseThrow().getState().equals("COMPLETED")) break;
                Thread.sleep(50);
            } while (System.nanoTime() < deadline);
            saga.resumeDue();
            assertThat(operations.findById(key).orElseThrow().getState()).isEqualTo("COMPLETED");
            assertThat(operations.findById(key).orElseThrow().getAttempts()).isEqualTo(phase.equals("after-commit") ? 2 : 1);
            assertThat(orders.findById(o.getId()).orElseThrow().getWorkflowStatus()).isEqualTo("CANCELLED");
            assertThat(outbox.findAll()).extracting(e -> e.getTopic()).containsExactlyInAnyOrder("order-events", "order_status_events_topic"); verify(payment, times(1)).execute(anyString(), anyMap());
            verify(stock, times(1)).release(o.getId());
        } finally {
            if (child.isAlive()) { child.destroyForcibly(); child.waitFor(10, TimeUnit.SECONDS); }
            java.nio.file.Files.deleteIfExists(marker);
        }
    }
    private String location(Class<?> type) throws Exception {
        return java.nio.file.Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
}
