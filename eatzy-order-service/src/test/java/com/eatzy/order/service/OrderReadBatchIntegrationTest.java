package com.eatzy.order.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.dto.*;
import com.eatzy.common.service.RedisGeoService;
import com.eatzy.order.designpattern.adapter.*;
import com.eatzy.order.domain.*;
import com.eatzy.order.domain.Order;
import com.eatzy.order.dto.response.ResOrderDTO;
import com.eatzy.order.mapper.OrderMapper;
import com.eatzy.order.repository.*;

import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import javax.sql.DataSource;

/** Actual reader/JPA/service and mapper; remote display data is explicit synthetic test data. */
@SpringJUnitConfig(OrderTransactionIntegrationTest.Config.class)
class OrderReadBatchIntegrationTest {
    @Autowired OrderRepository orders;
    @Autowired OrderEarningsSummaryRepository earnings;
    @Autowired OrderService service;
    @Autowired OrderReadBatchReader reader;
    @Autowired OrderMapper mapper;
    @Autowired AuthServiceClient auth;
    @Autowired RestaurantServiceClient restaurants;
    @Autowired PaymentServiceClient payment;
    @Autowired RedisGeoService geo;
    @Autowired OrderEnrichmentExecutor display;
    @Autowired EntityManagerFactory factory;
    @Autowired DataSource database;
    OrderMapper realMapper;
    final Map<Long, Long> reservations = new ConcurrentHashMap<>();
    org.hibernate.stat.Statistics statistics;

    void deleteFixtures() {
        var sql = new org.springframework.jdbc.core.JdbcTemplate(database);
        for (String table :
                List.of(
                        "order_outbox",
                        "order_operations",
                        "order_earnings_summary",
                        "order_item_options",
                        "order_items",
                        "voucher_order",
                        "orders")) sql.execute("delete from " + table);
    }

    @BeforeEach
    void setup() {
        deleteFixtures();
        reset(auth, restaurants, payment, geo, mapper);
        reservations.clear();
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        statistics = factory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        realMapper = new OrderMapper(auth, restaurants, payment, earnings, geo, display,
                new OrderTimeouts(key -> java.util.Map.of(), 15, 30, 30));
        doAnswer(
                        inv -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            long sql = statistics.getPrepareStatementCount();
                            var result = realMapper.toBatchDTOs(inv.getArgument(0));
                            assertThat(statistics.getPrepareStatementCount()).isEqualTo(sql);
                            return result;
                        })
                .when(mapper)
                .toBatchDTOs(any());
        when(auth.orderDisplay(any()))
                .thenAnswer(
                        inv -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            OrderActorBatch.Request r = inv.getArgument(0);
                            return new OrderActorBatch(
                                    r.userIds().stream()
                                            .map(
                                                    id ->
                                                            new OrderActorBatch.User(
                                                                    id,
                                                                    "Live " + id,
                                                                    "user" + id + "@example.test",
                                                                    "SYNTHETIC_PHONE"))
                                            .toList(),
                                    r.driverIds().stream()
                                            .map(
                                                    id ->
                                                            new OrderActorBatch.Driver(
                                                                    id,
                                                                    "https://images.example.test/driver",
                                                                    "MANUAL",
                                                                    "Synthetic vehicle",
                                                                    new BigDecimal("4.80"),
                                                                    5,
                                                                    "TEST-PLATE",
                                                                    reservations.get(id),
                                                                    true))
                                            .toList());
                        });
        when(restaurants.orderDisplay(any()))
                .thenAnswer(
                        inv -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            OrderCatalogBatch.Request r = inv.getArgument(0);
                            return new OrderCatalogBatch(
                                    r.restaurantIds().stream()
                                            .map(
                                                    id ->
                                                            new OrderCatalogBatch.Restaurant(
                                                                    id,
                                                                    "Live restaurant",
                                                                    "synthetic",
                                                                    "Synthetic address",
                                                                    null,
                                                                    BigDecimal.TEN,
                                                                    new BigDecimal("106")))
                                            .toList(),
                                    r.dishIds().stream()
                                            .map(
                                                    id ->
                                                            new OrderCatalogBatch.Dish(
                                                                    id,
                                                                    "Live dish",
                                                                    new BigDecimal("999.00")))
                                            .toList());
                        });
    }

    @AfterEach
    void clean() {
        deleteFixtures();
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    Order fixture(
            long customer,
            long restaurant,
            Long driver,
            String status,
            int itemCount,
            int optionCount) {
        var order =
                Order.builder()
                        .customerId(customer)
                        .restaurantId(restaurant)
                        .driverId(driver)
                        .orderStatus(status)
                        .workflowStatus("ACTIVE")
                        .paymentMethod("COD")
                        .paymentStatus("UNPAID")
                        .customerNameSnapshot("Snapshot customer")
                        .customerPhoneSnapshot("SNAPSHOT_PHONE")
                        .restaurantNameSnapshot("Snapshot restaurant")
                        .deliveryAddress("Synthetic destination")
                        .createdAt(Instant.parse("2026-11-01T00:00:00Z"))
                        .deliveryFee(BigDecimal.TEN)
                        .discountAmount(BigDecimal.ZERO)
                        .voucherIds(List.of())
                        .build();
        var items = new ArrayList<OrderItem>();
        for (int i = 0; i < itemCount; i++) {
            var item =
                    OrderItem.builder()
                            .order(order)
                            .dishId(7L + i)
                            .quantity(2)
                            .dishNameSnapshot("Snapshot dish " + i)
                            .unitPriceSnapshot(new BigDecimal("5.00"))
                            .priceAtPurchase(new BigDecimal("12.00"))
                            .build();
            var options = new ArrayList<OrderItemOption>();
            for (int j = 0; j < optionCount; j++)
                options.add(
                        OrderItemOption.builder()
                                .orderItem(item)
                                .menuOptionId(100L + j)
                                .optionName("Snapshot option")
                                .priceAtPurchase(BigDecimal.ONE)
                                .build());
            item.setOrderItemOptions(options);
            items.add(item);
        }
        order.setOrderItems(items);
        order.setSubtotal(new BigDecimal("12.00").multiply(BigDecimal.valueOf(itemCount)));
        order.setTotalAmount(order.getSubtotal().add(BigDecimal.TEN));
        return orders.saveAndFlush(order);
    }

    @SuppressWarnings("unchecked")
    List<ResOrderDTO> rows(com.eatzy.common.dto.ResultPaginationDTO page) {
        return (List<ResOrderDTO>) page.getResult();
    }

    @Test
    void oneHundredOrdersUseAtMostSevenSqlAndTwoDisplayRpcWithNoLazySqlAfterTransaction() {
        for (int i = 0; i < 100; i++) fixture(1, 2 + i % 2, 1000L + i, "DELIVERED", 2, 2);
        statistics.clear();
        var page = service.getOrdersDTOByCustomerIdWithSpec(1L, null, PageRequest.of(0, 100));
        assertThat(rows(page)).hasSize(100);
        assertThat(page.getMeta().getTotal()).isEqualTo(100);
        assertThat(statistics.getPrepareStatementCount()).isBetween(6L, 7L);
        verify(auth, times(1))
                .orderDisplay(
                        argThat(r -> r.userIds().size() == 101 && r.driverIds().size() == 100));
        verify(restaurants, times(1))
                .orderDisplay(argThat(r -> r.restaurantIds().size() == 2 && r.dishIds().isEmpty()));
        verifyNoInteractions(payment, geo);
        assertThat(rows(page).get(0).getOrderItems().get(0).getDish().getName())
                .startsWith("Snapshot dish");
    }

    @Test
    void stableTimestampTiesHaveDisjointPagesAndForeignFilterCannotEscapeCustomerScope() {
        for (int i = 0; i < 24; i++) fixture(i < 20 ? 1 : 99, 2, null, "DELIVERED", 1, 0);
        var filter =
                (org.springframework.data.jpa.domain.Specification<Order>)
                        (root, q, cb) ->
                                cb.or(
                                        cb.equal(root.get("customerId"), 99),
                                        cb.equal(root.get("orderStatus"), "DELIVERED"));
        var a = service.getOrdersDTOByCustomerIdWithSpec(1L, filter, PageRequest.of(0, 10));
        var b = service.getOrdersDTOByCustomerIdWithSpec(1L, filter, PageRequest.of(1, 10));
        assertThat(a.getMeta().getTotal()).isEqualTo(20);
        assertThat(a.getMeta().getPages()).isEqualTo(2);
        assertThat(a.getMeta().getPage()).isEqualTo(1);
        assertThat(rows(a).stream().map(ResOrderDTO::getId).toList())
                .doesNotContainAnyElementsOf(rows(b).stream().map(ResOrderDTO::getId).toList());
        assertThat(rows(a).stream().map(d -> d.getCustomer().getId())).containsOnly(1L);
    }

    @Test
    void legacyArraysRejectMoreThanOneHundredBeforeHydrationOrRpc() {
        for (int i = 0; i < 101; i++) fixture(1, 2, null, "READY", 0, 0);
        statistics.clear();
        assertThatThrownBy(() -> service.getOrdersDTOByRestaurantIdAndStatus(2L, "READY"))
                .hasMessageContaining("413");
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
        verifyNoInteractions(auth, restaurants, payment, geo);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ITEMS", "OPTIONS", "VOUCHERS"})
    void oversizedHistoricalGraphIsRejectedBeforeLoadingCollections(String kind) {
        var order =
                fixture(
                        1,
                        2,
                        null,
                        "DELIVERED",
                        kind.equals("ITEMS") ? 1001 : 1,
                        kind.equals("OPTIONS") ? 5001 : 0);
        if (kind.equals("VOUCHERS")) {
            order.setVoucherIds(java.util.stream.LongStream.rangeClosed(1, 1001).boxed().toList());
            orders.saveAndFlush(order);
        }
        statistics.clear();
        assertThatThrownBy(() -> service.getOrderDTOById(order.getId()))
                .hasMessageContaining("413");
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
        verifyNoInteractions(auth, restaurants, payment, geo);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DELIVERED", "REJECTED", "PENDING", "PREPARING"})
    void historicalOrUnacceptedOrdersNeverExposeLiveDriverGps(String status) {
        var order = fixture(1, 2, 3L, status, 1, 0);
        reservations.put(3L, order.getId());
        assertThat(service.getOrderDTOById(order.getId()).getDriver().getLatitude()).isNull();
        verifyNoInteractions(geo);
    }

    @Test
    void onlyTheCurrentAcceptedReservationCanExposeGpsEvenIfAnotherOldOrderStillLooksActive() {
        var stale = fixture(1, 2, 3L, "READY", 1, 0);
        var current = fixture(1, 2, 3L, "PICKED_UP", 1, 0);
        reservations.put(3L, current.getId());
        when(geo.getDriverLocations(anyCollection()))
                .thenReturn(Map.of(3L, new org.springframework.data.geo.Point(106.5, 10.5)));
        var page = service.getOrdersDTOByCustomerIdWithSpec(1L, null, PageRequest.of(0, 20));
        var dto =
                rows(page).stream()
                        .collect(java.util.stream.Collectors.toMap(ResOrderDTO::getId, d -> d));
        assertThat(dto.get(stale.getId()).getDriver().getLatitude()).isNull();
        assertThat(dto.get(current.getId()).getDriver().getLatitude()).isEqualTo(10.5);
        verify(geo, times(1)).getDriverLocations(List.of(3L));
    }

    @Test
    void pendingAcceptanceOrWorkflowAndInactiveDriverHideGps() {
        var order = fixture(1, 2, 3L, "READY", 1, 0);
        reservations.put(3L, order.getId());
        order.setAssignedAt(Instant.now());
        order = orders.saveAndFlush(order);
        assertThat(service.getOrderDTOById(order.getId()).getDriver().getLatitude()).isNull();
        verifyNoInteractions(geo);
        order.setAssignedAt(null);
        order.setWorkflowStatus("DELIVER_PENDING");
        order = orders.saveAndFlush(order);
        assertThat(service.getOrderDTOById(order.getId()).getDriver().getLatitude()).isNull();
        order.setWorkflowStatus("ACTIVE");
        order = orders.saveAndFlush(order);
        doReturn(
                        new OrderActorBatch(
                                List.of(),
                                List.of(
                                        new OrderActorBatch.Driver(
                                                3L,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                order.getId(),
                                                false))))
                .when(auth)
                .orderDisplay(any());
        when(geo.getDriverLocations(anyCollection()))
                .thenReturn(Map.of(3L, new org.springframework.data.geo.Point(106, 10)));
        assertThat(service.getOrderDTOById(order.getId()).getDriver().getLatitude()).isNull();
    }

    @Test
    void dependencyFailureKeepsSnapshotNamesIdsAndExactPurchaseAmounts() {
        var order = fixture(1, 2, 3L, "DELIVERED", 1, 1);
        doThrow(new IllegalStateException("synthetic outage")).when(auth).orderDisplay(any());
        doReturn(null).when(restaurants).orderDisplay(any());
        var dto = service.getOrderDTOById(order.getId());
        assertThat(dto.getCustomer().getName()).isEqualTo("Snapshot customer");
        assertThat(dto.getCustomer().getPhoneNumber()).isEqualTo("SNAPSHOT_PHONE");
        assertThat(dto.getRestaurant().getId()).isEqualTo(2);
        assertThat(dto.getRestaurant().getName()).isEqualTo("Snapshot restaurant");
        assertThat(dto.getTotalAmount()).isEqualByComparingTo("22.00");
        assertThat(dto.getOrderItems().get(0).getPriceAtPurchase()).isEqualByComparingTo("12.00");
        assertThat(dto.getOrderItems().get(0).getDish().getPrice()).isEqualByComparingTo("5.00");
        assertThat(dto.getRestaurantNetEarning()).isNull();
    }

    @Test
    void liveFallbackForHistoricalDishNeverRepricesTheOrderOrOverridesANewSnapshot() {
        var order = fixture(1, 2, null, "DELIVERED", 2, 0);
        order.getOrderItems().get(0).setDishNameSnapshot(null);
        orders.saveAndFlush(order);
        var dto = service.getOrderDTOById(order.getId());
        assertThat(dto.getOrderItems().get(0).getDish().getName()).isEqualTo("Live dish");
        assertThat(dto.getOrderItems().get(1).getDish().getName()).isEqualTo("Snapshot dish 1");
        assertThat(dto.getTotalAmount()).isEqualByComparingTo("34.00");
        verify(restaurants).orderDisplay(argThat(r -> r.dishIds().equals(List.of(7L))));
        verify(restaurants, never()).getDishById(anyLong());
    }

    @Test
    void unexpectedOrDuplicateDisplayIdsCannotAttachForeignIdentity() {
        var order = fixture(1, 2, null, "DELIVERED", 1, 0);
        doReturn(
                        new OrderActorBatch(
                                List.of(
                                        new OrderActorBatch.User(
                                                99L, "FOREIGN", null, "FOREIGN_PHONE")),
                                List.of()))
                .when(auth)
                .orderDisplay(any());
        assertThat(service.getOrderDTOById(order.getId()).getCustomer().getName())
                .isEqualTo("Snapshot customer");
        var user = new OrderActorBatch.User(1L, "AMBIGUOUS", null, null);
        doReturn(new OrderActorBatch(List.of(user, user), List.of()))
                .when(auth)
                .orderDisplay(any());
        assertThat(service.getOrderDTOById(order.getId()).getCustomer().getName())
                .isEqualTo("Snapshot customer");
    }

    @Test
    void batchEarningsAreLoadedInSqlOnceAndMapWithoutCycles() throws Exception {
        var order = fixture(1, 2, 3L, "DELIVERED", 1, 1);
        earnings.saveAndFlush(
                OrderEarningsSummary.builder()
                        .order(order)
                        .driverId(3L)
                        .restaurantId(2L)
                        .driverNetEarning(new BigDecimal("8.00"))
                        .restaurantNetEarning(new BigDecimal("9.00"))
                        .build());
        var dto = service.getOrderDTOById(order.getId());
        assertThat(dto.getDriverNetEarning()).isEqualByComparingTo("8.00");
        assertThat(dto.getRestaurantNetEarning()).isEqualByComparingTo("9.00");
        String json =
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .findAndRegisterModules()
                        .writeValueAsString(dto);
        assertThat(json)
                .doesNotContain(
                        "hibernateLazyInitializer", "requestFingerprint", "activeOperation");
        assertThat(json.length()).isLessThan(10000);
    }

    @Test
    void pageSizeIsCappedAndUnknownSortIsRejectedBeforeSqlOrRpc() {
        fixture(1, 2, null, "DELIVERED", 0, 0);
        var page = service.getOrdersDTOByCustomerIdWithSpec(1L, null, PageRequest.of(0, 1000));
        assertThat(page.getMeta().getPageSize()).isEqualTo(100);
        reset(auth, restaurants);
        statistics.clear();
        assertThatThrownBy(
                        () ->
                                service.getOrdersDTOByCustomerIdWithSpec(
                                        1L,
                                        null,
                                        PageRequest.of(0, 20, Sort.by("customer.password"))))
                .hasMessageContaining("400");
        assertThat(statistics.getPrepareStatementCount()).isZero();
        verifyNoInteractions(auth, restaurants);
    }

    @Test
    void emptyAndMissingReadsDoNotMakeDisplayCalls() {
        assertThat(service.getOrderDTOById(Long.MAX_VALUE)).isNull();
        assertThat(service.getActiveOrderDTOByDriverId(3L)).isNull();
        assertThat(rows(service.getOrdersDTOByCustomerIdWithSpec(1L, null, PageRequest.of(0, 20))))
                .isEmpty();
        verifyNoInteractions(auth, restaurants, payment, geo);
    }
    @Test void voucherDisplayLabelsAreBoundedAndUseTheCapturedCallerTokenOnly() {
        var order=fixture(1,2,null,"DELIVERED",1,0);
        order.setVoucherIds(java.util.stream.LongStream.rangeClosed(1,12).boxed().toList());orders.saveAndFlush(order);
        when(payment.getVoucherById(anyLong(),anyString())).thenAnswer(inv->{
            assertThat(org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication()).isNull();
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return Map.of("code","Synthetic label");
        });
        var jwt=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("synthetic-first").header("alg","none").subject("synthetic@example.test").build();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt));
        var result=service.getOrderDTOById(order.getId());assertThat(result.getVouchers()).hasSize(12);
        assertThat(result.getVouchers()).filteredOn(v->v.getCode()!=null).hasSize(10);
        verify(payment,times(10)).getVoucherById(anyLong(),eq("Bearer synthetic-first"));
        reset(payment);jwt=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("synthetic-second").header("alg","none").subject("other@example.test").build();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt));
        service.getOrderDTOById(order.getId());verify(payment,times(10)).getVoucherById(anyLong(),eq("Bearer synthetic-second"));
        verify(payment,never()).getVoucherById(anyLong(),eq("Bearer synthetic-first"));
    }
    @Test void internalReadsKeepVoucherIdsWithoutCallingCustomerLabelEndpoints() {
        var order=fixture(1,2,null,"DELIVERED",1,0);order.setVoucherIds(List.of(7L));orders.saveAndFlush(order);
        var result=service.getOrderDTOById(order.getId());assertThat(result.getVouchers()).hasSize(1);assertThat(result.getVouchers().get(0).getId()).isEqualTo(7L);assertThat(result.getVouchers().get(0).getCode()).isNull();verifyNoInteractions(payment);
    }

}
