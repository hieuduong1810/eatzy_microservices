package com.eatzy.order.service;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;
import java.util.concurrent.*;

class OrderEnrichmentExecutorTest {
    @Test
    void failuresAndNullValuesKeepOtherSuccessfulMetadata() {
        try (var executor = new OrderEnrichmentExecutor(2, 8, 1000)) {
            var tasks = new LinkedHashMap<String, Callable<Object>>();
            tasks.put(
                    "failed",
                    () -> {
                        throw new IllegalStateException("synthetic upstream failure");
                    });
            tasks.put("missing", () -> null);
            tasks.put("ok", () -> "value");
            assertThat(executor.resolve(tasks)).containsExactlyEntriesOf(Map.of("ok", "value"));
        }
    }

    @Test
    void allTasksShareOneDeadlineAndUnfinishedWorkIsInterruptedAndPurged() throws Exception {
        var entered = new CountDownLatch(2);
        var interrupted = new CountDownLatch(2);
        try (var executor = new OrderEnrichmentExecutor(2, 8, 200)) {
            Callable<Object> slow =
                    () -> {
                        entered.countDown();
                        try {
                            new CountDownLatch(1).await();
                            return null;
                        } catch (InterruptedException e) {
                            interrupted.countDown();
                            throw e;
                        }
                    };
            var tasks = new LinkedHashMap<String, Callable<Object>>();
            for (int i = 0; i < 8; i++) tasks.put("task" + i, slow);
            long start = System.nanoTime();
            assertThat(executor.resolve(tasks)).isEmpty();
            assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(1500);
            assertThat(entered.getCount()).isZero();
            assertThat(interrupted.await(1, TimeUnit.SECONDS)).isTrue();
            assertThat(executor.queued()).isZero();
        }
    }

    @Test
    void saturatedExecutorRejectsOptionalWorkWithoutGrowingQueueOrWaitingForCapacity()
            throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var callers = Executors.newSingleThreadExecutor();
        try (var executor = new OrderEnrichmentExecutor(1, 1, 1000)) {
            var first =
                    callers.submit(
                            () ->
                                    executor.resolve(
                                            Map.of(
                                                    "busy",
                                                    () -> {
                                                        entered.countDown();
                                                        release.await();
                                                        return "done";
                                                    })));
            assertThat(entered.await(1, TimeUnit.SECONDS)).isTrue();
            var tasks = new LinkedHashMap<String, Callable<Object>>();
            for (int i = 0; i < 100; i++) tasks.put("task" + i, () -> "queued");
            var results = executor.resolve(tasks);
            assertThat(results.size()).isLessThanOrEqualTo(1);
            assertThat(executor.queued()).isZero();
            release.countDown();
            first.get(2, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            callers.shutdownNow();
        }
    }

    @Test
    void sqlTransactionCannotInvokeDisplayWork() {
        try (var executor = new OrderEnrichmentExecutor(1, 1, 100)) {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            try {
                assertThatIllegalStateException()
                        .isThrownBy(() -> executor.resolve(Map.of("rpc", () -> "bad")))
                        .withMessageContaining("SQL commit");
            } finally {
                TransactionSynchronizationManager.setActualTransactionActive(false);
            }
            assertThat(executor.active()).isZero();
        }
    }

    @Test
    void callerInterruptionIsPreservedAndQueuedWorkIsCanceled() throws Exception {
        try (var executor = new OrderEnrichmentExecutor(1, 2, 1000)) {
            Thread.currentThread().interrupt();
            try {
                assertThat(
                                executor.resolve(
                                        Map.of(
                                                "rpc",
                                                () -> {
                                                    new CountDownLatch(1).await();
                                                    return null;
                                                })))
                        .isEmpty();
                assertThat(Thread.currentThread().isInterrupted()).isTrue();
            } finally {
                Thread.interrupted();
            }
            assertThat(executor.queued()).isZero();
        }
    }

    @Test
    void closedExecutorFallsBackWithoutThrowing() {
        var executor = new OrderEnrichmentExecutor(1, 1, 100);
        executor.close();
        assertThat(executor.resolve(Map.of("rpc", () -> "unavailable"))).isEmpty();
    }
}
