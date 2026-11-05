package com.eatzy.cart.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.cart.domain.*;
import com.eatzy.cart.dto.req.ReqCartDTO;
import com.eatzy.cart.repository.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.*;

@SpringJUnitConfig(CartWriteIntegrationTest.Config.class)
class CartWriteConcurrencyIntegrationTest {
    @Autowired CartRepository carts;
    @Autowired EventOutboxRepository outbox;
    @Autowired CartWriteCommands writes;
    @Autowired CartReadBatchReader reads;
    @Autowired PlatformTransactionManager manager;

    @BeforeEach
    void clean() {
        outbox.deleteAll();
        carts.deleteAll();
    }

    @AfterEach
    void removeFixtures() {
        clean();
    }

    ReqCartDTO request(int quantity) {
        return ReqCartDTO.builder()
                .restaurant(new ReqCartDTO.Restaurant(2L))
                .cartItems(
                        List.of(
                                ReqCartDTO.CartItem.builder()
                                        .dish(new ReqCartDTO.CartItem.Dish(3L))
                                        .quantity(quantity)
                                        .build()))
                .build();
    }

    @Test
    void staleReplacementCannotSilentlyOverwriteACommittedCart() throws Exception {
        var initial = writes.replace(42L, 2L, request(2), List.of());
        var snapshots = new CountDownLatch(2);
        var firstGo = new CountDownLatch(1);
        var secondGo = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first =
                    pool.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    tx -> {
                                                        loadSnapshot();
                                                        snapshots.countDown();
                                                        await(firstGo);
                                                        return writes.replace(
                                                                42L, 2L, request(3), List.of());
                                                    }));
            var stale =
                    pool.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    tx -> {
                                                        loadSnapshot();
                                                        snapshots.countDown();
                                                        await(secondGo);
                                                        return writes.replace(
                                                                42L, 2L, request(4), List.of());
                                                    }));
            assertThat(snapshots.await(10, TimeUnit.SECONDS)).isTrue();
            firstGo.countDown();
            first.get(15, TimeUnit.SECONDS);
            secondGo.countDown();
            assertThatThrownBy(() -> stale.get(15, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(
                            org.springframework.dao.OptimisticLockingFailureException.class);
            assertThat(reads.detail(initial.getId(), 42L).getCartItems())
                    .singleElement()
                    .satisfies(i -> assertThat(i.getQuantity()).isEqualTo(3));
            assertThat(outbox.count()).isEqualTo(2);
        } finally {
            firstGo.countDown();
            secondGo.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(
            named = "EATZY_AUDIT_MARIADB",
            matches = "true")
    void staleMissingSnapshotCannotCreateADuplicateCart() throws Exception {
        var snapshots = new CountDownLatch(2);
        var firstGo = new CountDownLatch(1);
        var secondGo = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first =
                    pool.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    tx -> {
                                                        assertThat(
                                                                        carts
                                                                                .findByCustomerIdAndRestaurantId(
                                                                                        42L, 2L))
                                                                .isEmpty();
                                                        snapshots.countDown();
                                                        await(firstGo);
                                                        return writes.replace(
                                                                42L, 2L, request(3), List.of());
                                                    }));
            var stale =
                    pool.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    tx -> {
                                                        assertThat(
                                                                        carts
                                                                                .findByCustomerIdAndRestaurantId(
                                                                                        42L, 2L))
                                                                .isEmpty();
                                                        snapshots.countDown();
                                                        await(secondGo);
                                                        return writes.replace(
                                                                42L, 2L, request(4), List.of());
                                                    }));
            assertThat(snapshots.await(10, TimeUnit.SECONDS)).isTrue();
            firstGo.countDown();
            first.get(15, TimeUnit.SECONDS);
            secondGo.countDown();
            assertThatThrownBy(() -> stale.get(15, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(
                            org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(carts.count()).isEqualTo(1);
            assertThat(outbox.count()).isEqualTo(1);
        } finally {
            firstGo.countDown();
            secondGo.countDown();
            pool.shutdownNow();
        }
    }

    void loadSnapshot() {
        var cart = carts.findByCustomerIdAndRestaurantId(42L, 2L).orElseThrow();
        cart.getCartItems().forEach(i -> i.getCartItemOptions().size());
    }

    void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS))
                throw new IllegalStateException("Fixture barrier timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
