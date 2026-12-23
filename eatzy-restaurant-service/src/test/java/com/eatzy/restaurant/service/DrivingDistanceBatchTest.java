package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.service.MapboxService;
import com.eatzy.restaurant.domain.Restaurant;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

class DrivingDistanceBatchTest {
    MapboxService mapbox = mock(MapboxService.class);

    List<Restaurant> targets(int count) {
        return java.util.stream.LongStream.rangeClosed(1, count)
                .mapToObj(
                        id ->
                                Restaurant.builder()
                                        .id(id)
                                        .latitude(BigDecimal.valueOf(id))
                                        .longitude(BigDecimal.TEN)
                                        .build())
                .toList();
    }

    @Test
    void concurrentCallsNeverExceedTheSharedWorkerLimit() throws Exception {
        var active = new AtomicInteger();
        var maximum = new AtomicInteger();
        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        when(mapbox.getRequiredDrivingDistance(any(), any(), any(), any()))
                .thenAnswer(
                        invocation -> {
                            int running = active.incrementAndGet();
                            maximum.accumulateAndGet(running, Math::max);
                            entered.countDown();
                            try {
                                if (!release.await(5, TimeUnit.SECONDS))
                                    throw new IllegalStateException("test timed out");
                                return BigDecimal.ONE;
                            } finally {
                                active.decrementAndGet();
                            }
                        });
        var caller = Executors.newFixedThreadPool(2);
        try (var batch = new DrivingDistanceBatch(mapbox, 5000, 2, 4)) {
            var result =
                    caller.submit(
                            () -> batch.lookup(targets(10), BigDecimal.ZERO, BigDecimal.ZERO));
            var other =
                    caller.submit(
                            () -> batch.lookup(targets(10), BigDecimal.ZERO, BigDecimal.ZERO));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            release.countDown();
            assertThat(result.get(5, TimeUnit.SECONDS)).hasSize(10);
            assertThat(other.get(5, TimeUnit.SECONDS)).hasSize(10);
            assertThat(maximum.get()).isEqualTo(2);
        } finally {
            release.countDown();
            caller.shutdownNow();
        }
    }

    @Test
    void providerFailureCannotBeMistakenForAnEmptySuccessfulSearch() {
        when(mapbox.getRequiredDrivingDistance(any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("synthetic-secret"));
        try (var batch = new DrivingDistanceBatch(mapbox, 1000, 2, 4)) {
            assertThatThrownBy(() -> batch.lookup(targets(2), BigDecimal.ZERO, BigDecimal.ZERO))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                    .hasMessageContaining("503")
                    .hasMessageNotContaining("synthetic-secret");
        }
    }

    @Test
    void oneDeadlineBoundsAllCandidatesRatherThanResettingForEachRestaurant() {
        when(mapbox.getRequiredDrivingDistance(any(), any(), any(), any()))
                .thenAnswer(
                        invocation -> {
                            new CountDownLatch(1).await(5, TimeUnit.SECONDS);
                            return BigDecimal.ONE;
                        });
        try (var batch = new DrivingDistanceBatch(mapbox, 100, 2, 4)) {
            long started = System.nanoTime();
            assertThatThrownBy(() -> batch.lookup(targets(200), BigDecimal.ZERO, BigDecimal.ZERO))
                    .hasMessageContaining("budget exceeded");
            assertThat(java.time.Duration.ofNanos(System.nanoTime() - started))
                    .isLessThan(java.time.Duration.ofSeconds(3));
        }
    }

    @Test
    void missingCoordinatesAndExcessCandidatesNeverReachTheProvider() {
        try (var batch = new DrivingDistanceBatch(mapbox, 1000, 2, 4)) {
            assertThat(
                            batch.lookup(
                                    List.of(Restaurant.builder().id(1L).build()),
                                    BigDecimal.ZERO,
                                    BigDecimal.ZERO))
                    .isEmpty();
            assertThatThrownBy(() -> batch.lookup(targets(201), BigDecimal.ZERO, BigDecimal.ZERO))
                    .isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(mapbox);
        }
    }

    @Test
    void fullSharedQueueRejectsNewRequestsInsteadOfGrowingUnbounded() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(mapbox.getRequiredDrivingDistance(any(), any(), any(), any()))
                .thenAnswer(
                        invocation -> {
                            entered.countDown();
                            if (!release.await(5, TimeUnit.SECONDS))
                                throw new IllegalStateException("test timed out");
                            return BigDecimal.ONE;
                        });
        var callers = Executors.newFixedThreadPool(2);
        try (var batch = new DrivingDistanceBatch(mapbox, 5000, 1, 1)) {
            var first =
                    callers.submit(
                            () -> batch.lookup(targets(1), BigDecimal.ZERO, BigDecimal.ZERO));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            var second =
                    callers.submit(
                            () -> batch.lookup(targets(1), BigDecimal.ZERO, BigDecimal.ZERO));
            var workers =
                    (ThreadPoolExecutor)
                            org.springframework.test.util.ReflectionTestUtils.getField(
                                    batch, "workers");
            long waitUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (workers.getQueue().isEmpty() && System.nanoTime() < waitUntil)
                java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
            assertThat(workers.getQueue()).hasSize(1);
            assertThatThrownBy(() -> batch.lookup(targets(1), BigDecimal.ZERO, BigDecimal.ZERO))
                    .hasMessageContaining("busy");
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            callers.shutdownNow();
        }
    }
}
