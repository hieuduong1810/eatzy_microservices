package com.eatzy.common.outbox;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;

/** A monotonic per-poll allowance; DB calls and producer send() retain their own timeouts. */
public final class OutboxPublishWindow {
    private final long totalNanos;
    private final long maxWaitNanos;
    private final LongSupplier clock;
    private final long started;

    public static OutboxPublishWindow start() {
        return new OutboxPublishWindow(
                Duration.ofSeconds(10), Duration.ofSeconds(5), System::nanoTime);
    }

    public OutboxPublishWindow(Duration total, Duration maxWait, LongSupplier clock) {
        totalNanos = Objects.requireNonNull(total).toNanos();
        maxWaitNanos = Objects.requireNonNull(maxWait).toNanos();
        if (totalNanos <= 0 || maxWaitNanos <= 0)
            throw new IllegalArgumentException("Publish window and wait cap must be positive");
        this.clock = Objects.requireNonNull(clock);
        started = clock.getAsLong();
    }

    public boolean isExpired() {
        return remainingNanos() == 0;
    }

    public long kafkaWaitNanos() {
        return Math.min(maxWaitNanos, remainingNanos());
    }

    private long remainingNanos() {
        // Subtraction also handles nanoTime's signed wrap, for these short intervals.
        long elapsed = clock.getAsLong() - started;
        return elapsed >= totalNanos ? 0 : totalNanos - elapsed;
    }
}
