package com.eatzy.common.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.*;

class SystemSettingsTest {
    private final AtomicReference<String> stored = new AtomicReference<>("20");
    private final AtomicInteger reads = new AtomicInteger();
    private final AtomicLong clock = new AtomicLong();
    private final SystemSettings settings = new SystemSettings(key -> {
        reads.incrementAndGet();
        if (stored.get() == null) throw new IllegalStateException("service is down");
        return Map.of("configValue", stored.get());
    }, clock::get);

    private int minutes() { return settings.whole("MINUTES", 15, 1, 1440); }
    private void later() { clock.addAndGet(Duration.ofSeconds(16).toNanos()); }

    @Test
    void anEditIsUsedAfterTheShortCacheAndNotReadOnEveryCall() {
        assertThat(minutes()).isEqualTo(20);
        stored.set("25");
        assertThat(minutes()).isEqualTo(20);
        assertThat(reads).hasValue(1);
        later();
        assertThat(minutes()).isEqualTo(25);
    }

    @Test
    void anOutageKeepsTheLastGoodValueAndIsNotRetriedOnEveryCall() {
        minutes();
        stored.set(null);
        later();
        assertThat(minutes()).isEqualTo(20);
        assertThat(minutes()).isEqualTo(20);
        assertThat(reads).hasValue(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "abc", "0", "-5", "1441", "2.5", "1e999999999"})
    void anUnusableValueFallsBackToTheDefault(String value) {
        stored.set(value);
        assertThat(minutes()).isEqualTo(15);
    }

    @Test
    void aDistanceMayHaveDecimals() {
        stored.set("7.5");
        assertThat(settings.decimal("KM", BigDecimal.TEN, BigDecimal.ONE, BigDecimal.valueOf(50))).isEqualByComparingTo("7.5");
    }
}
