package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.dto.req.MenuQuoteRequest;
import com.eatzy.restaurant.repository.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.*;
import org.springframework.context.annotation.*;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Force two absent-key locking reads before either insert, on MariaDB Repeatable Read. */
@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_MARIADB", matches = "true")
@SpringJUnitConfig({
    StockReservationIntegrationTest.Config.class,
    StockGapLockIntegrationTest.Config.class
})
class StockGapLockIntegrationTest {
    @Autowired StockReservationService service;

    @Autowired
    @Qualifier("stockReservationRepository")
    StockReservationRepository actual;

    @Autowired
    @Qualifier("gatedStockIntents")
    StockReservationRepository rows;

    @Autowired DishRepository dishes;
    @Autowired RestaurantRepository restaurants;

    @Configuration
    static class Config {
        @Bean
        @Primary
        StockReservationRepository gatedStockIntents(
                @Qualifier("stockReservationRepository") StockReservationRepository delegate) {
            return mock(
                    StockReservationRepository.class,
                    org.mockito.AdditionalAnswers.delegatesTo(delegate));
        }
    }

    @Test
    void missingIntentGapDeadlockRetriesWithoutOversellingOrDoubleRestoringStock()
            throws Exception {
        var restaurant =
                restaurants.saveAndFlush(
                        Restaurant.builder()
                                .slug("forced-gap-lock")
                                .name("Synthetic")
                                .status("OPEN")
                                .build());
        var dish =
                dishes.saveAndFlush(
                        Dish.builder()
                                .restaurant(restaurant)
                                .name("Last stock")
                                .price(BigDecimal.TEN)
                                .availabilityQuantity(3)
                                .build());
        var request =
                new StockReservationService.Request(
                        restaurant.getId(),
                        List.of(new MenuQuoteRequest.Item(dish.getId(), 2, List.of())),
                        BigDecimal.valueOf(20));
        var barrier = new CyclicBarrier(2);
        var seen = ConcurrentHashMap.<Long>newKeySet();
        var deadlocks = new AtomicInteger();
        doAnswer(
                        call -> {
                            Long id = call.getArgument(0);
                            var result = actual.findLocked(id);
                            if (result.isEmpty() && seen.add(id))
                                barrier.await(15, TimeUnit.SECONDS);
                            return result;
                        })
                .when(rows)
                .findLocked(anyLong());
        doAnswer(
                        call -> {
                            try {
                                return actual.saveAndFlush(call.getArgument(0));
                            } catch (PessimisticLockingFailureException conflict) {
                                deadlocks.incrementAndGet();
                                throw conflict;
                            }
                        })
                .when(rows)
                .saveAndFlush(any(StockReservation.class));
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> service.reserve(101L, request));
            var b = pool.submit(() -> service.reserve(102L, request));
            var first = a.get(30, TimeUnit.SECONDS);
            var second = b.get(30, TimeUnit.SECONDS);
            assertThat(List.of(first.get("success"), second.get("success")))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(deadlocks.get()).isGreaterThanOrEqualTo(1);
            assertThat(actual.count()).isEqualTo(2);
            assertThat(dishes.findById(dish.getId()).orElseThrow().getAvailabilityQuantity())
                    .isOne();
            assertThat(service.reserve(101L, request)).isEqualTo(first);
            assertThat(service.reserve(102L, request)).isEqualTo(second);
            Long winner = Boolean.TRUE.equals(first.get("success")) ? 101L : 102L;
            service.release(winner);
            service.release(winner);
            assertThat(dishes.findById(dish.getId()).orElseThrow().getAvailabilityQuantity())
                    .isEqualTo(3);
            assertThat(actual.count()).isEqualTo(2);
        } finally {
            pool.shutdownNow();
            reset(rows);
            actual.deleteAll();
            dishes.deleteAll();
            restaurants.deleteAll();
        }
    }
}
