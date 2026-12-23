package com.eatzy.order.service;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Optional display data only. Pricing, authorization and Saga participants must not use this. */
@Component
public class OrderEnrichmentExecutor implements AutoCloseable {
    private final ThreadPoolExecutor workers;
    private final long budgetNanos;

    public OrderEnrichmentExecutor() {
        this(4, 32, 2000);
    }

    OrderEnrichmentExecutor(int threads, int queue, long timeoutMillis) {
        var sequence = new AtomicInteger();
        budgetNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        workers =
                new ThreadPoolExecutor(
                        threads,
                        threads,
                        30,
                        TimeUnit.SECONDS,
                        new ArrayBlockingQueue<>(queue),
                        r -> {
                            var t = new Thread(r, "order-display-" + sequence.incrementAndGet());
                            t.setDaemon(true);
                            return t;
                        },
                        new ThreadPoolExecutor.AbortPolicy());
        workers.allowCoreThreadTimeOut(true);
    }

    public Map<String, Object> resolve(Map<String, Callable<Object>> requests) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isActualTransactionActive())
            throw new IllegalStateException("Display RPCs must run after SQL commit");
        long started = System.nanoTime();
        var submitted = new LinkedHashMap<String, Future<Object>>();
        var result = new HashMap<String, Object>();
        try {
            for (var request : requests.entrySet()) {
                if (System.nanoTime() - started >= budgetNanos) break;
                try {
                    submitted.put(
                            request.getKey(),
                            workers.submit(
                                    () ->
                                            System.nanoTime() - started >= budgetNanos
                                                    ? null
                                                    : request.getValue().call()));
                } catch (RejectedExecutionException overloaded) {
                    /* display fallback, never a financial decision */
                }
            }
            for (var request : submitted.entrySet()) {
                long remaining = budgetNanos - (System.nanoTime() - started);
                try {
                    Object value =
                            request.getValue().get(Math.max(0, remaining), TimeUnit.NANOSECONDS);
                    if (value != null) result.put(request.getKey(), value);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (ExecutionException
                        | TimeoutException
                        | CancellationException unavailable) {
                    /* retain trusted snapshots and IDs */
                }
            }
            return result;
        } finally {
            submitted.values().stream().filter(f -> !f.isDone()).forEach(f -> f.cancel(true));
            workers.purge();
        }
    }

    int active() {
        return workers.getActiveCount();
    }

    int queued() {
        return workers.getQueue().size();
    }

    @jakarta.annotation.PreDestroy
    @Override
    public void close() {
        workers.shutdownNow();
    }
}
