package com.eatzy.restaurant.ops.service;

import com.eatzy.restaurant.domain.Restaurant;
import com.github.benmanes.caffeine.cache.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.*;
import java.util.Set;

/**
 * Counts how often customers open the page of a store, per hour. The Advisor reads from it how many
 * people came while the store was closed.
 */
@Service
public class StoreViews {
    private static final Logger log = LoggerFactory.getLogger(StoreViews.class);
    /** The app asks for the same page again when it comes back to it: that is one visit. */
    private static final Duration ONE_VISIT = Duration.ofMinutes(10);

    private final JdbcTemplate jdbc;
    private final OpsService ops;
    private final Clock clock;
    private final Cache<String, Boolean> visits =
            Caffeine.newBuilder().maximumSize(50_000).expireAfterWrite(ONE_VISIT).build();

    @org.springframework.beans.factory.annotation.Autowired
    public StoreViews(javax.sql.DataSource source, OpsService ops) {
        this(source, ops, Clock.systemUTC());
    }

    StoreViews(javax.sql.DataSource source, OpsService ops, Clock clock) {
        this.jdbc = new JdbcTemplate(source);
        this.ops = ops;
        this.clock = clock;
    }

    /** {@code customerId} is null for somebody who is not signed in. Never fails: the page matters more. */
    public void opened(Restaurant store, Long customerId) {
        try {
            if (customerId != null
                    && visits.asMap().putIfAbsent(customerId + ":" + store.getId(), true) != null) return;
            LocalDateTime now = LocalDateTime.now(clock.withZone(SoldOutLog.LOCAL));
            jdbc.update(
                    "insert into store_view_hourly (restaurant_id, day, hour, is_open, views) values (?, ?, ?, ?, 1)"
                            + " on duplicate key update views = views + 1",
                    store.getId(), now.toLocalDate().toString(), now.getHour(), isOpen(store, now) ? 1 : 0);
        } catch (RuntimeException failure) {
            log.warn("Store view not counted: restaurant={}, failure={}", store.getId(), failure.getClass().getSimpleName());
        }
    }

    /** The switch of the owner, and the opening hours when there are any. */
    private boolean isOpen(Restaurant store, LocalDateTime now) {
        return Set.of("ACTIVE", "OPEN").contains(String.valueOf(store.getStatus()))
                && (ops.listHours(store.getId()).isEmpty() || ops.isOpenAt(store.getId(), now));
    }
}
