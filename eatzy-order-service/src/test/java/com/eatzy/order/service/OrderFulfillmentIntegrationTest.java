package com.eatzy.order.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.order.domain.Order;
import com.eatzy.order.dto.response.ResOrderDTO;
import com.eatzy.order.kafka.OrderEventProducer;
import com.eatzy.order.mapper.OrderMapper;
import com.eatzy.order.repository.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

@SpringJUnitConfig(OrderTransactionIntegrationTest.Config.class)
class OrderFulfillmentIntegrationTest {
    @Autowired OrderRepository orders;
    @Autowired OrderOutboxRepository outbox;
    @Autowired OrderOperationRepository operations;
    @Autowired OrderService service;
    @Autowired OrderFulfillmentCommands commands;
    @Autowired OrderMapper mapper;
    @Autowired PlatformTransactionManager manager;
    @MockitoSpyBean OrderEventProducer events;

    @BeforeEach
    void clean() {
        outbox.deleteAll();
        operations.deleteAll();
        orders.deleteAll();
        reset(mapper, events);
        when(mapper.toResOrderDTO(any()))
                .thenAnswer(
                        inv -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            var order = (Order) inv.getArgument(0);
                            var dto = new ResOrderDTO();
                            dto.setId(order.getId());
                            dto.setOrderStatus(order.getOrderStatus());
                            dto.setPreparingAt(order.getPreparingAt());
                            return dto;
                        });
    }

    Order fixture(String status) {
        return orders.saveAndFlush(
                Order.builder()
                        .customerId(1L)
                        .restaurantId(2L)
                        .driverId(3L)
                        .orderStatus(status)
                        .paymentMethod("COD")
                        .paymentStatus("UNPAID")
                        .workflowStatus("ACTIVE")
                        .createdAt(Instant.now())
                        .subtotal(new BigDecimal("100"))
                        .deliveryFee(new BigDecimal("10"))
                        .totalAmount(new BigDecimal("110"))
                        .voucherIds(List.of())
                        .orderItems(List.of())
                        .build());
    }

    /** Mỗi bước ghi đúng một thông báo và đúng một sự kiện cho kho nguyên liệu và Advisor. */
    void assertSteps(int steps) {
        for (String topic : List.of("order-events", "order_status_events_topic"))
            assertThat(outbox.findAll()).filteredOn(e -> topic.equals(e.getTopic())).hasSize(steps);
        assertThat(outbox.count()).isEqualTo(2L * steps);
    }

    ResOrderDTO call(String action, Long id) throws Exception {
        return switch (action) {
            case "ACCEPT" -> service.acceptOrderByRestaurant(id);
            case "READY" -> service.markOrderAsReady(id);
            case "PICKUP" -> service.markOrderAsPickedUp(id, 3L);
            default -> service.markOrderAsArrived(id, 3L);
        };
    }

    static String target(String action) {
        return switch (action) {
            case "ACCEPT" -> "PREPARING";
            case "READY" -> "READY";
            case "PICKUP" -> "PICKED_UP";
            default -> "ARRIVED";
        };
    }

    static Stream<Arguments> states() {
        var allowed =
                Map.of(
                        "ACCEPT",
                        Set.of("PENDING", "PREPARING"),
                        "READY",
                        Set.of("PREPARING", "DRIVER_ASSIGNED", "READY"),
                        "PICKUP",
                        Set.of("DRIVER_ASSIGNED", "READY", "PICKED_UP"),
                        "ARRIVE",
                        Set.of("PICKED_UP", "ARRIVED"));
        return allowed.keySet().stream()
                .flatMap(
                        action ->
                                Arrays.stream(
                                                com.eatzy.order.designpattern.state.OrderStatus
                                                        .values())
                                        .map(
                                                state ->
                                                        Arguments.of(
                                                                action,
                                                                state.name(),
                                                                allowed.get(action)
                                                                        .contains(state.name()))));
    }

    @ParameterizedTest
    @MethodSource("states")
    void everyStateRejectsIllegalStepsOrCommitsExactlyOneEvent(
            String action, String status, boolean allowed) throws Exception {
        var order = fixture(status);
        if (allowed) {
            assertThat(call(action, order.getId()).getOrderStatus()).isEqualTo(target(action));
            assertSteps(status.equals(target(action)) ? 0 : 1);
        } else {
            assertThatThrownBy(() -> call(action, order.getId()))
                    .isInstanceOf(IdInvalidException.class);
            assertThat(orders.findById(order.getId()).orElseThrow().getOrderStatus())
                    .isEqualTo(status);
            assertThat(outbox.count()).isZero();
            verifyNoInteractions(mapper);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACCEPT", "READY", "PICKUP", "ARRIVE"})
    void pendingWorkflowAndUnconfirmedFundingBlockEvenStepRetries(String action) throws Exception {
        var order = fixture(target(action));
        Long id = order.getId();
        order.setWorkflowStatus("CANCEL_PENDING");
        orders.saveAndFlush(order);
        assertThatThrownBy(() -> call(action, id)).hasMessageContaining("409");
        order = orders.findById(order.getId()).orElseThrow();
        order.setWorkflowStatus("ACTIVE");
        order.setPaymentMethod("WALLET");
        order.setPaymentStatus("UNPAID");
        orders.saveAndFlush(order);
        assertThatThrownBy(() -> call(action, id)).isInstanceOf(IdInvalidException.class);
        assertThat(outbox.count()).isZero();
    }

    @Test
    void wrongDriverOrUnacceptedAssignmentCannotMoveTheOrder() {
        var order = fixture("READY");
        assertThatThrownBy(() -> service.markOrderAsPickedUp(order.getId(), 99L))
                .isInstanceOf(IdInvalidException.class);
        order.setAssignedAt(Instant.now());
        orders.saveAndFlush(order);
        assertThatThrownBy(() -> service.markOrderAsPickedUp(order.getId(), 3L))
                .isInstanceOf(IdInvalidException.class);
        assertThat(outbox.count()).isZero();
    }

    @Test
    void nullHistoricalStatusProducesValidationFailureWithoutAnEvent() {
        var order = fixture(null);
        assertThatThrownBy(() -> service.acceptOrderByRestaurant(order.getId()))
                .isInstanceOf(IdInvalidException.class);
        assertThat(outbox.count()).isZero();
    }

    @Test
    void eventFailureAfterRealSqlFlushRollsBackStateAndOutbox() {
        var order = fixture("PENDING");
        doAnswer(
                        inv -> {
                            inv.callRealMethod();
                            outbox.flush();
                            throw new IllegalStateException("synthetic after event insert");
                        })
                .when(events)
                .publishOrderStatusChanged(any());
        assertThatThrownBy(() -> service.acceptOrderByRestaurant(order.getId()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(orders.findById(order.getId()).orElseThrow().getOrderStatus())
                .isEqualTo("PENDING");
        assertThat(outbox.count()).isZero();
        verifyNoInteractions(mapper);
    }

    @Test
    void responseEnrichmentFailureCannotRollBackACommittedStepAndRetryDoesNotDuplicateIt()
            throws Exception {
        var order = fixture("PENDING");
        doThrow(new IllegalStateException("synthetic response failure"))
                .when(mapper)
                .toResOrderDTO(any());
        assertThatThrownBy(() -> service.acceptOrderByRestaurant(order.getId()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(orders.findById(order.getId()).orElseThrow().getOrderStatus())
                .isEqualTo("PREPARING");
        assertSteps(1);
        reset(mapper);
        when(mapper.toResOrderDTO(any())).thenReturn(new ResOrderDTO());
        service.acceptOrderByRestaurant(order.getId());
        assertSteps(1);
    }

    @Test
    void callerCanComposeSqlCommandsAtomicallyWithoutAccidentallyPerformingRpc() {
        var order = fixture("PENDING");
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        s -> {
                            try {
                                commands.accept(order.getId());
                            } catch (Exception ex) {
                                throw new IllegalStateException(ex);
                            }
                            s.setRollbackOnly();
                        });
        assertThat(orders.findById(order.getId()).orElseThrow().getOrderStatus())
                .isEqualTo("PENDING");
        assertThat(outbox.count()).isZero();
        verifyNoInteractions(mapper);
        assertThatThrownBy(
                        () ->
                                new TransactionTemplate(manager)
                                        .executeWithoutResult(
                                                s -> {
                                                    try {
                                                        service.acceptOrderByRestaurant(
                                                                order.getId());
                                                    } catch (RuntimeException ex) {
                                                        throw ex;
                                                    } catch (Exception ex) {
                                                        throw new IllegalStateException(ex);
                                                    }
                                                }))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void simultaneousAcceptRetriesReturnSuccessWithOneStateChangeAndOneEvent() throws Exception {
        var order = fixture("PENDING");
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            Callable<ResOrderDTO> run =
                    () -> {
                        start.await();
                        return service.acceptOrderByRestaurant(order.getId());
                    };
            var a = pool.submit(run);
            var b = pool.submit(run);
            start.countDown();
            assertThat(a.get(15, TimeUnit.SECONDS).getOrderStatus()).isEqualTo("PREPARING");
            assertThat(b.get(15, TimeUnit.SECONDS).getOrderStatus()).isEqualTo("PREPARING");
            assertSteps(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void slowResponseEnrichmentDoesNotHoldTheOrderLock() throws Exception {
        var order = fixture("PENDING");
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var sequence = new AtomicInteger();
        var pool = Executors.newFixedThreadPool(2);
        doAnswer(
                        inv -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            if (sequence.getAndIncrement() == 0) {
                                entered.countDown();
                                if (!release.await(10, TimeUnit.SECONDS))
                                    throw new IllegalStateException("fixture timeout");
                            }
                            return new ResOrderDTO();
                        })
                .when(mapper)
                .toResOrderDTO(any());
        try {
            var accepting = pool.submit(() -> service.acceptOrderByRestaurant(order.getId()));
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
            var ready = pool.submit(() -> service.markOrderAsReady(order.getId()));
            ready.get(5, TimeUnit.SECONDS);
            release.countDown();
            accepting.get(10, TimeUnit.SECONDS);
            assertThat(orders.findById(order.getId()).orElseThrow().getOrderStatus())
                    .isEqualTo("READY");
            assertSteps(2);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void eachStepStampsItsMilestoneForAdvisor() throws Exception {
        var id = fixture("PENDING").getId();
        for (String action : List.of("ACCEPT", "READY", "PICKUP")) call(action, id);
        var saved = orders.findById(id).orElseThrow();
        assertThat(saved.getAcceptedAt()).isNotNull();
        assertThat(saved.getReadyAt()).isAfterOrEqualTo(saved.getAcceptedAt());
        assertThat(saved.getPickedUpAt()).isAfterOrEqualTo(saved.getReadyAt());
    }
}
