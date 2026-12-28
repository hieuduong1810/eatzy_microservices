package com.eatzy.order.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.service.*;
import com.eatzy.order.designpattern.adapter.*;
import com.eatzy.order.designpattern.context.OrderCreationContext;
import com.eatzy.order.designpattern.cor.*;
import com.eatzy.order.designpattern.facade.OrderCreationFacade;
import com.eatzy.order.designpattern.template.DefaultDeliveryFeeCalculator;
import com.eatzy.order.domain.*;
import com.eatzy.order.domain.Order;
import com.eatzy.order.dto.request.ReqOrderDTO;
import com.eatzy.order.dto.response.ResOrderDTO;
import com.eatzy.order.kafka.*;
import com.eatzy.order.mapper.OrderMapper;
import com.eatzy.order.repository.*;

import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

import javax.sql.DataSource;

/** Real order DB/transactions/outbox; external participants and Kafka are simulated explicitly. */
@SpringJUnitConfig(OrderTransactionIntegrationTest.Config.class)
class OrderTransactionIntegrationTest {
    @Autowired OrderRepository orders;
    @Autowired OrderItemRepository items;
    @Autowired OrderOperationRepository operations;
    @Autowired OrderOutboxRepository outbox;
    @Autowired OrderCreationFacade facade;
    @Autowired OrderSagaService saga;
    @Autowired OrderService service;
    @Autowired CustomerValidationHandler validation;
    @Autowired PaymentServiceClient payment;
    @Autowired SagaPaymentClient participant;
    @Autowired StockServiceClient stock;
    @Autowired AuthServiceClient auth;
    @Autowired OrderMapper mapper;

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    OrderEventProducer events;

    @Autowired KafkaTemplate<String, Object> kafka;
    @Autowired PlatformTransactionManager manager;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper json;

    private static void authenticate() {
        Jwt jwt =
                Jwt.withTokenValue("test")
                        .header("alg", "none")
                        .subject("customer@example.test")
                        .claim("user", Map.of("id", 1L))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(jwt, null, List.of()));
    }

    @BeforeEach
    void setup() throws Exception {
        outbox.deleteAll();
        operations.deleteAll();
        orders.deleteAll();
        reset(validation, payment, participant, stock, auth, mapper, kafka, events);
        when(stock.reserve(anyLong(), anyMap()))
                .thenReturn(Map.of("success", true, "state", "RESERVED"));
        when(stock.release(anyLong())).thenReturn(Map.of("success", true, "state", "RELEASED"));
        when(stock.consume(anyLong())).thenReturn(Map.of("success", true, "state", "CONSUMED"));
        authenticate();
        doAnswer(
                        inv -> {
                            OrderCreationContext c = inv.getArgument(0);
                            c.setSubtotal(new BigDecimal("100"));
                            c.setCustomerData(Map.of("name", "Synthetic customer"));
                            c.setDeliveryFee(new BigDecimal("10"));
                            c.setRestaurantData(Map.of("ownerId", 3L));
                            c.setOrderItems(List.of());
                            return null;
                        })
                .when(validation)
                .handle(any());
        when(payment.calculateCommissions(any(), any()))
                .thenReturn(
                        Map.of(
                                "driverEarnings",
                                new BigDecimal("8"),
                                "restaurantEarnings",
                                new BigDecimal("80")));
        when(mapper.toResOrderDTO(any()))
                .thenAnswer(
                        inv -> {
                            Order o = inv.getArgument(0);
                            ResOrderDTO d = new ResOrderDTO();
                            d.setId(o.getId());
                            d.setOrderStatus(o.getOrderStatus());
                            d.setPaymentStatus(o.getPaymentStatus());
                            d.setWorkflowStatus(o.getWorkflowStatus());
                            return d;
                        });
        when(participant.execute(anyString(), anyMap()))
                .thenReturn(Map.of("success", true, "status", "UNPAID"));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void dependencyConnectionFailureBeforeIntentReturns503WithoutAnyWrite(boolean identityFailure)
            throws Exception {
        var unavailable = mock(feign.RetryableException.class);
        if (identityFailure) doThrow(unavailable).when(validation).handle(any());
        else doThrow(unavailable).when(payment).calculateCommissions(any(), any());
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> create("synthetic-outage-request-001"))
                .isInstanceOfSatisfying(
                        org.springframework.web.server.ResponseStatusException.class,
                        failure -> {
                            assertThat(failure.getStatusCode().value()).isEqualTo(503);
                            assertThat(failure.getReason())
                                    .isEqualTo(
                                            "Required order service is unavailable; retry later");
                        });
        assertThat(orders.count()).isZero();
        assertThat(operations.count()).isZero();
        assertThat(outbox.count()).isZero();
        verifyNoInteractions(stock, participant);
    }

    ReqOrderDTO request() {
        ReqOrderDTO r = new ReqOrderDTO();
        r.setCustomer(new ReqOrderDTO.Customer(1L));
        r.setRestaurant(new ReqOrderDTO.Restaurant(2L));
        r.setPaymentMethod("COD");
        r.setDeliveryAddress("Test address");
        r.setDeliveryLatitude(10.0);
        r.setDeliveryLongitude(106.0);
        return r;
    }

    ResOrderDTO create(String key) throws Exception {
        return facade.createOrder(request(), "127.0.0.1", "https://example.test", key);
    }

    void due(String key) {
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        s -> {
                            var op = operations.findById(key).orElseThrow();
                            op.setNextAttemptAt(Instant.now().minusSeconds(1));
                            operations.save(op);
                        });
    }

    @Test
    void timeoutKeepsCommittedIntentAndDurableRetry() throws Exception {
        when(participant.execute(anyString(), anyMap()))
                .thenThrow(new IllegalStateException("lost response"));
        var result = create("timeout-request-001");
        assertThat(orders.count()).isOne();
        assertThat(result.getWorkflowStatus()).isEqualTo("INITIATE_PENDING");
        assertThat(operations.findAll().get(0).getState()).isEqualTo("READY");
        assertThat(outbox.count()).isZero();
    }

    @Test
    void recoveryUsesSameOperationAndCreatesEventsOnce() throws Exception {
        when(participant.execute(anyString(), anyMap()))
                .thenThrow(new IllegalStateException("offline"));
        var result = create("recovery-request-001");
        String key = orders.findById(result.getId()).orElseThrow().getActiveOperation();
        doReturn(Map.of("success", true, "status", "UNPAID"))
                .when(participant)
                .execute(anyString(), anyMap());
        due(key);
        saga.run(key);
        saga.run(key);
        assertThat(orders.findById(result.getId()).orElseThrow().getWorkflowStatus())
                .isEqualTo("ACTIVE");
        assertThat(outbox.count()).isEqualTo(2);
        verify(participant, times(2)).execute(eq(key), anyMap());
    }

    @Test
    void requestReplayDoesNotCreateAnotherOrderOrCapture() throws Exception {
        var a = create("replay-request-0001");
        var b = create("replay-request-0001");
        assertThat(a.getId()).isEqualTo(b.getId());
        assertThat(orders.count()).isOne();
        verify(participant, times(1)).execute(anyString(), anyMap());
    }

    @Test
    void clientCannotForgePaidStateDriverOrServerCalculatedTotals() throws Exception {
        var request = request();
        request.setPaymentStatus("PAID");
        request.setOrderStatus("DELIVERED");
        request.setDriver(new ReqOrderDTO.Driver(99L));
        request.setSubtotal(BigDecimal.ZERO);
        request.setTotalAmount(BigDecimal.ZERO);
        var dto =
                facade.createOrder(
                        request, "127.0.0.1", "https://example.test", "forged-state-00001");
        var saved = orders.findById(dto.getId()).orElseThrow();
        assertThat(saved.getOrderStatus()).isEqualTo("PENDING");
        assertThat(saved.getPaymentStatus()).isEqualTo("UNPAID");
        assertThat(saved.getDriverId()).isNull();
        assertThat(saved.getTotalAmount()).isEqualByComparingTo("110");
    }

    @Test
    void conflictingIdempotencyKeyIsRejected() throws Exception {
        create("conflict-request-001");
        var changed = request();
        changed.setDeliveryAddress("Different address");
        assertThatThrownBy(
                        () ->
                                facade.createOrder(
                                        changed,
                                        "127.0.0.1",
                                        "https://example.test",
                                        "conflict-request-001"))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("409");
        assertThat(orders.count()).isOne();
    }

    @Test
    void outerRollbackCannotEraseIntentAfterRemoteCapture() throws Exception {
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        status -> {
                            try {
                                create("outer-rollback-0001");
                            } catch (Exception e) {
                                throw new RuntimeException(e);
                            }
                            status.setRollbackOnly();
                        });
        assertThat(orders.count()).isOne();
        assertThat(outbox.count()).isEqualTo(2);
    }

    @Test
    void declinedPaymentQueuesCompensationInsteadOfDeletingAudit() throws Exception {
        when(participant.execute(anyString(), anyMap()))
                .thenAnswer(
                        i ->
                                "INITIATE".equals(((Map<?, ?>) i.getArgument(1)).get("action"))
                                        ? Map.of(
                                                "success",
                                                false,
                                                "terminal",
                                                true,
                                                "status",
                                                "REJECTED")
                                        : Map.of("success", true, "status", "CANCELLED"));
        var d = create("declined-request-01");
        assertThat(d.getOrderStatus()).isEqualTo("REJECTED");
        saga.runForOrder(d.getId());
        assertThat(orders.findById(d.getId()).orElseThrow().getWorkflowStatus())
                .isEqualTo("CANCELLED");
        assertThat(operations.count()).isEqualTo(2);
    }

    @Test
    void rolledBackDomainWritesDoNotLeaveOutboxEvents() {
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        tx -> {
                            events.publishTrackPlaceOrder(1L, 2L);
                            tx.setRollbackOnly();
                        });
        assertThat(outbox.count()).isZero();
        verifyNoInteractions(participant);
    }

    @Test
    void failureAfterRemoteCommitBeforeLocalFinalizeKeepsRecoverableCommand() throws Exception {
        doThrow(new IllegalStateException("injected finalization failure"))
                .doCallRealMethod()
                .when(events)
                .publishOrderCreated(any());
        var result = create("finalize-fault-0001");
        var order = orders.findById(result.getId()).orElseThrow();
        String key = order.getActiveOperation();
        assertThat(order.getWorkflowStatus()).isEqualTo("INITIATE_PENDING");
        assertThat(outbox.count()).isZero();
        assertThat(operations.findById(key).orElseThrow().getState()).isEqualTo("READY");
        due(key);
        saga.run(key);
        saga.run(key);
        assertThat(orders.findById(result.getId()).orElseThrow().getWorkflowStatus())
                .isEqualTo("ACTIVE");
        assertThat(outbox.count()).isEqualTo(2);
        verify(participant, times(2)).execute(eq(key), anyMap());
    }

    @Test
    void simultaneousIdenticalRequestsShareOneOrder() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Long> work =
                    () -> {
                        authenticate();
                        go.await();
                        try {
                            return create("concurrent-request-1").getId();
                        } finally {
                            SecurityContextHolder.clearContext();
                        }
                    };
            var a = pool.submit(work);
            var b = pool.submit(work);
            go.countDown();
            assertThat(a.get(15, TimeUnit.SECONDS)).isEqualTo(b.get(15, TimeUnit.SECONDS));
            assertThat(orders.count()).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    Order assigned(String status) {
        return orders.saveAndFlush(
                Order.builder()
                        .customerId(1L)
                        .restaurantId(2L)
                        .restaurantOwnerId(3L)
                        .driverId(7L)
                        .requestKey("fixture-" + java.util.UUID.randomUUID())
                        .orderStatus(status)
                        .workflowStatus("ACTIVE")
                        .paymentMethod("COD")
                        .paymentStatus("UNPAID")
                        .createdAt(Instant.now())
                        .subtotal(new BigDecimal("100"))
                        .deliveryFee(new BigDecimal("10"))
                        .discountAmount(BigDecimal.ZERO)
                        .driverEarningSnapshot(new BigDecimal("8"))
                        .restaurantEarningSnapshot(new BigDecimal("80"))
                        .totalAmount(new BigDecimal("110"))
                        .assignedAt(Instant.now())
                        .voucherIds(List.of())
                        .orderItems(List.of())
                        .build());
    }

    @Test
    void driverAcceptanceIsReplaySafeAndPreservesReady() throws Exception {
        var o = assigned("READY");
        service.acceptOrderByDriver(o.getId(), 7L);
        service.acceptOrderByDriver(o.getId(), 7L);
        var saved = orders.findById(o.getId()).orElseThrow();
        assertThat(saved.getOrderStatus()).isEqualTo("READY");
        assertThat(saved.getAssignedAt()).isNull();
        verify(participant, times(1))
                .execute(anyString(), argThat(c -> "COD_COLLECT".equals(c.get("action"))));
    }

    @Test
    void acceptedDriverCannotRejectAndLeaveCodDebited() throws Exception {
        var o = assigned("PREPARING");
        service.acceptOrderByDriver(o.getId(), 7L);
        assertThatThrownBy(() -> service.rejectOrderByDriver(o.getId(), 7L))
                .hasMessageContaining("accepted delivery");
        assertThat(orders.findById(o.getId()).orElseThrow().getDriverId()).isEqualTo(7L);
    }

    private List<Map<String, Object>> statusEvents() throws Exception {
        List<Map<String, Object>> found = new ArrayList<>();
        for (var row : outbox.findAll())
            if ("order_status_events_topic".equals(row.getTopic()))
                found.add(
                        json.readValue(
                                row.getPayload(),
                                new com.fasterxml.jackson.core.type.TypeReference<>() {}));
        return found;
    }

    @Test
    void completedDeliveryEmitsOneStatusEventWithDishesForIngredientStock() throws Exception {
        var o = assigned("ARRIVED");
        var line = new OrderItem();
        line.setOrder(o);
        line.setDishId(35L);
        line.setQuantity(2);
        line.setPriceAtPurchase(new BigDecimal("50"));
        items.saveAndFlush(line);
        when(participant.execute(anyString(), anyMap())).thenReturn(Map.of("success", true));
        assertThat(service.markOrderAsDelivered(o.getId(), 7L).getOrderStatus())
                .isEqualTo("DELIVERED");
        service.markOrderAsDelivered(o.getId(), 7L);
        assertThat(statusEvents()).hasSize(1);
        var event = statusEvents().get(0);
        assertThat(event)
                .containsEntry("status", "DELIVERED")
                .containsEntry("prevStatus", "ARRIVED")
                .containsEntry("restaurantId", o.getRestaurantId().intValue());
        assertThat((List<Map<String, Object>>) event.get("items"))
                .singleElement()
                .satisfies(i -> assertThat(i).containsEntry("dishId", 35).containsEntry("qty", 2));
    }

    @Test
    void cancellationRecordsWhoCancelled() throws Exception {
        when(participant.execute(anyString(), anyMap()))
                .thenReturn(Map.of("success", true, "status", "CANCELLED"));
        var byCustomer = assigned("PREPARING");
        service.cancelOrder(byCustomer.getId(), "customer request");
        var a = orders.findById(byCustomer.getId()).orElseThrow();
        assertThat(a.getCancelledBy()).isEqualTo("CUSTOMER");
        assertThat(a.getCancelledAt()).isNotNull();
        assertThat(a.getRejectedAt()).isNull();
        var byRestaurant = assigned("PREPARING");
        service.rejectOrderByRestaurant(byRestaurant.getId(), "out of stock");
        var b = orders.findById(byRestaurant.getId()).orElseThrow();
        assertThat(b.getCancelledBy()).isEqualTo("RESTAURANT");
        assertThat(b.getRejectedAt()).isNotNull();
        assertThat(statusEvents())
                .extracting(e -> e.get("cancelledBy"))
                .containsExactlyInAnyOrder("CUSTOMER", "RESTAURANT");
    }

    @Test
    void refundFailureNeverReportsRefundedAndRemainsRetryable() throws Exception {
        var o = assigned("PREPARING");
        when(participant.execute(anyString(), anyMap()))
                .thenThrow(new IllegalStateException("payment down"));
        var d = service.cancelOrder(o.getId(), "customer request");
        assertThat(d.getPaymentStatus()).isEqualTo("UNPAID");
        assertThat(d.getWorkflowStatus()).isEqualTo("CANCEL_PENDING");
        verifyNoInteractions(auth);
    }

    @Test
    void deliveryIsNotFinalUntilSettlementAndTripCompletionAreConfirmed() throws Exception {
        var o = assigned("ARRIVED");
        when(participant.execute(anyString(), anyMap()))
                .thenThrow(new IllegalStateException("payment down"));
        var d = service.markOrderAsDelivered(o.getId(), 7L);
        assertThat(d.getOrderStatus()).isEqualTo("ARRIVED");
        assertThat(d.getWorkflowStatus()).isEqualTo("DELIVER_PENDING");
        verify(auth, never()).completeDriverTrip(anyLong(), anyLong());
    }

    @Test
    void historicalPaidOrderRequiresReconciliationInsteadOfSilentlyLosingItsRefund() {
        var o = assigned("PREPARING");
        o.setRequestKey(null);
        o.setPaymentMethod("WALLET");
        o.setPaymentStatus("PAID");
        orders.saveAndFlush(o);
        assertThatThrownBy(() -> service.cancelOrder(o.getId(), "cancel"))
                .hasMessageContaining("reconciliation");
        assertThat(orders.findById(o.getId()).orElseThrow().getPaymentStatus()).isEqualTo("PAID");
        verifyNoInteractions(participant);
    }

    @Test
    void customerCannotCancelAfterDriverAcceptance() {
        var o = assigned("DRIVER_ASSIGNED");
        assertThatThrownBy(() -> service.cancelOrder(o.getId(), "cancel"))
                .hasMessageContaining("limited");
        verifyNoInteractions(participant);
    }

    /** Both calls enter together; only controlled business conflicts may lose the race. */
    private List<Boolean> race(Callable<?> first, Callable<?> second) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CyclicBarrier(2);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (var command : List.of(first, second)) results.add(pool.submit(() -> {
                authenticate();
                try {
                    gate.await(10, TimeUnit.SECONDS);
                    command.call();
                    return true;
                } catch (org.springframework.web.server.ResponseStatusException conflict) {
                    assertThat(conflict.getStatusCode().value()).isEqualTo(409);
                    return false;
                } catch (com.eatzy.common.exception.IdInvalidException conflict) {
                    assertThat(conflict.getMessage()).contains("Cannot transition");
                    return false;
                } finally { SecurityContextHolder.clearContext(); }
            }));
            return List.of(results.get(0).get(20, TimeUnit.SECONDS), results.get(1).get(20, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void cancellationRacingDriverAcceptanceLeavesOneConsistentWorkflow() throws Exception {
        var order = assigned("PREPARING");
        var outcomes = race(() -> service.cancelOrder(order.getId(), "race"),
                () -> service.acceptOrderByDriver(order.getId(), 7L));
        assertThat(outcomes).contains(true);
        // Drain durable work, including a command superseded while its remote call was in flight.
        saga.runForOrder(order.getId());
        var saved = orders.findById(order.getId()).orElseThrow();
        if ("REJECTED".equals(saved.getOrderStatus())) {
            assertThat(saved.getWorkflowStatus()).isEqualTo("CANCELLED");
            verify(stock, times(1)).release(order.getId());
        } else {
            assertThat(saved.getOrderStatus()).isEqualTo("DRIVER_ASSIGNED");
            assertThat(saved.getWorkflowStatus()).isEqualTo("ACTIVE");
            assertThat(saved.getAssignedAt()).isNull();
            verify(stock, never()).release(order.getId());
        }
        verify(auth, never()).completeDriverTrip(anyLong(), anyLong());
        verify(stock, never()).consume(anyLong());
    }

    @Test
    void cancellationRacingReadyCannotResurrectCancelledOrder() throws Exception {
        var order = assigned("PREPARING");
        var outcomes = race(() -> service.cancelOrder(order.getId(), "race"),
                () -> service.markOrderAsReady(order.getId()));
        assertThat(outcomes).containsExactlyInAnyOrder(true, false);
        var saved = orders.findById(order.getId()).orElseThrow();
        if ("REJECTED".equals(saved.getOrderStatus())) {
            assertThat(saved.getWorkflowStatus()).isEqualTo("CANCELLED");
            verify(stock, times(1)).release(order.getId());
            assertThatThrownBy(() -> service.markOrderAsReady(order.getId())).isInstanceOfAny(
                    org.springframework.web.server.ResponseStatusException.class,
                    com.eatzy.common.exception.IdInvalidException.class);
        } else {
            assertThat(saved.getOrderStatus()).isEqualTo("READY");
            assertThat(saved.getWorkflowStatus()).isEqualTo("ACTIVE");
            verify(stock, never()).release(order.getId());
        }
        verify(stock, never()).consume(anyLong());
        verify(auth, never()).completeDriverTrip(anyLong(), anyLong());
    }

    @Test
    void outboxSurvivesBrokerFailureAndRetriesSameEventId() throws Exception {
        create("outbox-request-0001");
        when(kafka.send(any(org.apache.kafka.clients.producer.ProducerRecord.class)))
                .thenThrow(new IllegalStateException("offline"));
        var publisher = new OrderOutboxPublisher(outbox, kafka, json, manager);
        publisher.publishDue();
        assertThat(outbox.findAll()).allMatch(row -> !row.isPublished());
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        s ->
                                outbox.findAll()
                                        .forEach(
                                                row -> {
                                                    row.setNextAttemptAt(
                                                            Instant.now().minusSeconds(1));
                                                    outbox.save(row);
                                                }));
        when(kafka.send(any(org.apache.kafka.clients.producer.ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        publisher.publishDue();
        assertThat(outbox.findAll()).allMatch(OrderOutboxEvent::isPublished);
    }

    @Test
    void menuSalesAggregateOnlyDeliveredLinesAndDoNotMultiplyLineTotalsAgain() {
        var delivered =
                Order.builder()
                        .restaurantId(2L)
                        .customerId(1L)
                        .orderStatus("DELIVERED")
                        .createdAt(Instant.now())
                        .build();
        var first =
                OrderItem.builder()
                        .order(delivered)
                        .dishId(7L)
                        .quantity(2)
                        .priceAtPurchase(new BigDecimal("20"))
                        .build();
        var second =
                OrderItem.builder()
                        .order(delivered)
                        .dishId(7L)
                        .quantity(1)
                        .priceAtPurchase(new BigDecimal("15"))
                        .build();
        delivered.setOrderItems(List.of(first, second));
        orders.saveAndFlush(delivered);
        var cancelled =
                Order.builder()
                        .restaurantId(2L)
                        .customerId(1L)
                        .orderStatus("REJECTED")
                        .createdAt(Instant.now())
                        .build();
        cancelled.setOrderItems(
                List.of(
                        OrderItem.builder()
                                .order(cancelled)
                                .dishId(7L)
                                .quantity(99)
                                .priceAtPurchase(new BigDecimal("999"))
                                .build()));
        orders.saveAndFlush(cancelled);
        var result = items.dishSales(2L);
        assertThat(result).hasSize(1);
        assertThat(result.get(0).getQuantity()).isEqualTo(3L);
        assertThat(result.get(0).getRevenue()).isEqualByComparingTo("35");
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = OrderRepository.class)
    @Import({
        OrderCreationFacade.class,
        OrderService.class,
        OrderEventProducer.class,
        OrderCleanupService.class,
        OrderTimeouts.class,
        OrderSagaService.class,
        OrderSnapshotReader.class,
        OrderReportReader.class,
        OrderFulfillmentCommands.class,
        OrderReadBatchReader.class,
        OrderEnrichmentExecutor.class
    })
    static class Config {
        @Bean
        DataSource dataSource() {
            if ("true".equals(System.getenv("EATZY_AUDIT_MARIADB"))) {
                return new DriverManagerDataSource(
                        "jdbc:mariadb://127.0.0.1:13317/eatzy_audit", "audit", "audit-local-only");
            }
            return new DriverManagerDataSource(
                    "jdbc:h2:mem:order-audit;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000", "sa", "");
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(ds);
            factory.setPackagesToScan("com.eatzy.order.domain");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
            return factory;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory emf) {
            return new JpaTransactionManager(emf);
        }

        @Bean
        CustomerValidationHandler customerValidationHandler() {
            return mock(CustomerValidationHandler.class, RETURNS_SELF);
        }

        @Bean
        RestaurantValidationHandler restaurantValidationHandler() {
            return mock(RestaurantValidationHandler.class);
        }

        @Bean
        DeliveryFeeValidationHandler deliveryFeeValidationHandler() {
            return mock(DeliveryFeeValidationHandler.class);
        }

        @Bean
        OrderItemsValidationHandler orderItemsValidationHandler() {
            return mock(OrderItemsValidationHandler.class);
        }

        @Bean
        com.fasterxml.jackson.databind.ObjectMapper objectMapper() {
            return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        }

        @Bean
        SagaPaymentClient sagaPaymentClient() {
            return mock(SagaPaymentClient.class);
        }

        @Bean
        StockServiceClient stockServiceClient() {
            return mock(StockServiceClient.class);
        }

        @Bean
        PaymentServiceClient paymentServiceClient() {
            return mock(PaymentServiceClient.class);
        }

        @Bean
        OrderMapper orderMapper() {
            return mock(OrderMapper.class);
        }

        @Bean
        KafkaTemplate<String, Object> kafkaTemplate() {
            return mock(KafkaTemplate.class);
        }

        @Bean
        AuthServiceClient authServiceClient() {
            return mock(AuthServiceClient.class);
        }

        @Bean
        RestaurantServiceClient restaurantServiceClient() {
            return mock(RestaurantServiceClient.class);
        }

        @Bean
        SystemConfigServiceClient systemConfigServiceClient() {
            return mock(SystemConfigServiceClient.class);
        }

        @Bean
        MapboxService mapboxService() {
            return mock(MapboxService.class);
        }

        @Bean
        DefaultDeliveryFeeCalculator deliveryFeeCalculator() {
            return mock(DefaultDeliveryFeeCalculator.class);
        }

        @Bean
        DynamicPricingService dynamicPricingService() {
            return mock(DynamicPricingService.class);
        }

        @Bean
        RedisRejectionService redisRejectionService() {
            return mock(RedisRejectionService.class);
        }

        @Bean
        RedisGeoService redisGeoService() {
            return mock(RedisGeoService.class);
        }

        @Bean
        OrderEarningsSummaryService earningsSummaryService() {
            return mock(OrderEarningsSummaryService.class);
        }
    }
}
