package com.eatzy.restaurant.service;

import com.eatzy.common.service.MapboxService;
import com.eatzy.restaurant.domain.Restaurant;

import jakarta.annotation.PreDestroy;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Exact driving distances with one phase deadline and a bounded, shared worker pool. */
@Service
public class DrivingDistanceBatch implements AutoCloseable {
    private record Target(Long id, BigDecimal latitude, BigDecimal longitude) {}

    private record Result(Long id, BigDecimal distance) {}

    private final MapboxService mapbox;
    private final long budgetMillis;
    private final int parallelism;
    private final ThreadPoolExecutor workers;

    public DrivingDistanceBatch(
            MapboxService mapbox,
            @Value("${eatzy.nearby.routing-budget-ms:4000}") long budgetMillis,
            @Value("${eatzy.nearby.routing-workers:8}") int parallelism,
            @Value("${eatzy.nearby.routing-queue:32}") int queueCapacity) {
        if (budgetMillis < 1
                || budgetMillis > 10000
                || parallelism < 1
                || parallelism > 16
                || queueCapacity < 1
                || queueCapacity > 128)
            throw new IllegalArgumentException("Invalid nearby routing budget");
        this.mapbox = mapbox;
        this.budgetMillis = budgetMillis;
        this.parallelism = parallelism;
        AtomicInteger sequence = new AtomicInteger();
        workers =
                new ThreadPoolExecutor(
                        parallelism,
                        parallelism,
                        0,
                        TimeUnit.SECONDS,
                        new ArrayBlockingQueue<>(queueCapacity),
                        work -> {
                            Thread thread =
                                    new Thread(
                                            work, "nearby-routing-" + sequence.incrementAndGet());
                            thread.setDaemon(true);
                            return thread;
                        },
                        new ThreadPoolExecutor.AbortPolicy());
    }

    public Map<Long, BigDecimal> lookup(
            List<Restaurant> restaurants, BigDecimal latitude, BigDecimal longitude) {
        if (restaurants.size() > 200 || latitude == null || longitude == null)
            throw new IllegalArgumentException("Invalid nearby routing candidates");
        // Never pass managed JPA entities to worker threads.
        List<Target> targets =
                restaurants.stream()
                        .filter(r -> r.getLatitude() != null && r.getLongitude() != null)
                        .map(r -> new Target(r.getId(), r.getLatitude(), r.getLongitude()))
                        .toList();
        if (targets.isEmpty()) return Map.of();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMillis);
        CompletionService<Result> completed = new ExecutorCompletionService<>(workers);
        List<Future<Result>> submitted = new ArrayList<>();
        Map<Long, BigDecimal> distances = new HashMap<>();
        int next = 0, received = 0;
        try {
            while (received < targets.size()) {
                while (next < targets.size() && next - received < parallelism) {
                    Target target = targets.get(next++);
                    submitted.add(
                            completed.submit(
                                    () ->
                                            new Result(
                                                    target.id(),
                                                    mapbox.getRequiredDrivingDistance(
                                                            latitude,
                                                            longitude,
                                                            target.latitude(),
                                                            target.longitude()))));
                }
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) throw unavailable("Nearby routing budget exceeded");
                Future<Result> finished = completed.poll(remaining, TimeUnit.NANOSECONDS);
                if (finished == null) throw unavailable("Nearby routing budget exceeded");
                Result result = finished.get();
                received++;
                if (result.distance() != null) distances.put(result.id(), result.distance());
            }
            return Map.copyOf(distances);
        } catch (RejectedExecutionException busy) {
            throw unavailable("Nearby routing is busy; retry later");
        } catch (ExecutionException failed) {
            throw unavailable("Routing provider is unavailable");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable("Nearby routing was interrupted");
        } finally {
            submitted.forEach(
                    future -> {
                        if (!future.isDone()) future.cancel(true);
                    });
            workers.purge();
        }
    }

    private ResponseStatusException unavailable(String message) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, message);
    }

    @Override
    @PreDestroy
    public void close() {
        workers.shutdownNow();
    }
}
