package com.eatzy.common.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Numbers an administrator changes in system_configuration, read again after 15 seconds. A missing or
 * unusable value never stops an order: the last good value stays in use, or the given default.
 */
public final class SystemSettings {
    private static final Logger log = LoggerFactory.getLogger(SystemSettings.class);
    private static final long REFRESH_NANOS = Duration.ofSeconds(15).toNanos();

    private record Entry(BigDecimal value, long readAt) {}

    private final Function<String, Map<String, Object>> source;
    private final LongSupplier clock;
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    public SystemSettings(Function<String, Map<String, Object>> source) {
        this(source, System::nanoTime);
    }

    SystemSettings(Function<String, Map<String, Object>> source, LongSupplier clock) {
        this.source = source;
        this.clock = clock;
    }

    public int whole(String key, int fallback, int min, int max) {
        return read(key, BigDecimal.valueOf(fallback), BigDecimal.valueOf(min), BigDecimal.valueOf(max), 0)
                .intValueExact();
    }

    public BigDecimal decimal(String key, BigDecimal fallback, BigDecimal min, BigDecimal max) {
        return read(key, fallback, min, max, 2);
    }

    private BigDecimal read(String key, BigDecimal fallback, BigDecimal min, BigDecimal max, int scale) {
        long now = clock.getAsLong();
        Entry known = entries.get(key);
        if (known != null && now - known.readAt() < REFRESH_NANOS) return known.value();
        BigDecimal value = known != null ? known.value() : fallback;
        try {
            var row = source.apply(key);
            Object raw = row == null ? null : row.get("configValue");
            if (raw == null || raw.toString().length() > 32) throw new IllegalArgumentException("missing");
            var parsed = new BigDecimal(raw.toString().trim());
            if (parsed.compareTo(min) < 0 || parsed.compareTo(max) > 0
                    || parsed.stripTrailingZeros().scale() > scale)
                throw new IllegalArgumentException("out of range");
            value = parsed;
        } catch (RuntimeException unusable) {
            log.warn("System setting {} is unusable ({}), using {}", key, unusable.getClass().getSimpleName(), value);
        }
        entries.put(key, new Entry(value, now));
        return value;
    }
}
