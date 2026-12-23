package com.eatzy.common.outbox;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

class OutboxPublishWindowTest {
    @Test
    void initialFutureWaitIsCappedAtFiveSeconds() {
        var clock = new AtomicLong();
        var w = new OutboxPublishWindow(Duration.ofSeconds(10), Duration.ofSeconds(5), clock::get);
        assertThat(w.kafkaWaitNanos()).isEqualTo(TimeUnit.SECONDS.toNanos(5));
        assertThat(w.isExpired()).isFalse();
    }

    @Test
    void previousWorkConsumesTheRemainingAllowance() {
        var clock = new AtomicLong();
        var w = new OutboxPublishWindow(Duration.ofSeconds(10), Duration.ofSeconds(5), clock::get);
        clock.set(TimeUnit.SECONDS.toNanos(7));
        assertThat(w.kafkaWaitNanos()).isEqualTo(TimeUnit.SECONDS.toNanos(3));
    }

    @Test
    void atAndAfterTheDeadlineNoFutureWaitRemains() {
        var clock = new AtomicLong();
        var w = new OutboxPublishWindow(Duration.ofSeconds(10), Duration.ofSeconds(5), clock::get);
        clock.set(TimeUnit.SECONDS.toNanos(10));
        assertThat(w.kafkaWaitNanos()).isZero();
        assertThat(w.isExpired()).isTrue();
        clock.set(TimeUnit.SECONDS.toNanos(30));
        assertThat(w.kafkaWaitNanos()).isZero();
    }

    @Test
    void signedNanoTimeWrapDoesNotResetTheAllowance() {
        var clock = new AtomicLong(Long.MAX_VALUE - 5);
        var w = new OutboxPublishWindow(Duration.ofNanos(30), Duration.ofNanos(25), clock::get);
        clock.set(Long.MIN_VALUE + 4);
        assertThat(w.kafkaWaitNanos()).isEqualTo(20);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void nonpositiveTotalIsRejected(long nanos) {
        assertThatThrownBy(
                        () ->
                                new OutboxPublishWindow(
                                        Duration.ofNanos(nanos), Duration.ofSeconds(5), () -> 0L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void nonpositiveWaitCapIsRejected(long nanos) {
        assertThatThrownBy(
                        () ->
                                new OutboxPublishWindow(
                                        Duration.ofSeconds(10), Duration.ofNanos(nanos), () -> 0L))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
