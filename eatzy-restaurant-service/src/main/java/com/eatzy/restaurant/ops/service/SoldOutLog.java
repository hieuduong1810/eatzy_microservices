package com.eatzy.restaurant.ops.service;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/**
 * Notes at which hour a dish ran out, for the Advisor: what was sold that day is then less than what
 * people wanted. Call it after every change of stock, in the same transaction.
 */
@Service
public class SoldOutLog {
    public static final ZoneId LOCAL = ZoneId.of("Asia/Ho_Chi_Minh");

    private final NamedParameterJdbcTemplate jdbc;
    private final CookablePortions portions;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public SoldOutLog(javax.sql.DataSource source, CookablePortions portions) {
        this(source, portions, Clock.systemUTC());
    }

    SoldOutLog(javax.sql.DataSource source, CookablePortions portions, Clock clock) {
        this.jdbc = new NamedParameterJdbcTemplate(source);
        this.portions = portions;
        this.clock = clock;
    }

    /** These dishes, and those cooked from the same ingredients. */
    public void dishesChanged(Collection<Long> dishIds) {
        if (dishIds.isEmpty()) return;
        var all = new TreeSet<>(dishIds);
        all.addAll(
                jdbc.queryForList(
                        "select distinct other.dish_id from dish_ingredients b join dish_ingredients other"
                                + " on other.ingredient_id = b.ingredient_id where b.dish_id in (:ids)",
                        Map.of("ids", dishIds),
                        Long.class));
        note(all);
    }

    public void ingredientsChanged(Collection<Long> ingredientIds) {
        if (ingredientIds.isEmpty()) return;
        note(new TreeSet<>(
                jdbc.queryForList(
                        "select distinct dish_id from dish_ingredients where ingredient_id in (:ids)",
                        Map.of("ids", ingredientIds),
                        Long.class)));
    }

    private void note(Set<Long> dishIds) {
        if (dishIds.isEmpty()) return;
        Instant now = clock.instant();
        ZonedDateTime local = now.atZone(LOCAL);
        String day = local.toLocalDate().toString();
        Map<Long, Integer> cookable = portions.of(dishIds);
        var noted = new HashSet<>(
                jdbc.queryForList(
                        "select dish_id from dish_sold_out where day = :day and dish_id in (:ids)",
                        Map.of("day", day, "ids", dishIds),
                        Long.class));
        jdbc.query(
                "select id, restaurant_id, availability_quantity from dishes where id in (:ids) order by id",
                Map.of("ids", dishIds),
                row -> {
                    long dish = row.getLong(1);
                    boolean isOut = row.getInt(3) <= 0 || cookable.getOrDefault(dish, 1) <= 0;
                    if (isOut && !noted.contains(dish))
                        jdbc.update(
                                "insert ignore into dish_sold_out (day, dish_id, restaurant_id, sold_out_hour,"
                                        + " sold_out_at) values (:day, :dish, :restaurant, :hour, :at)",
                                Map.of("day", day, "dish", dish, "restaurant", row.getLong(2),
                                        "hour", local.getHour(), "at", Timestamp.from(now)));
                    else if (!isOut && noted.contains(dish))
                        jdbc.update(
                                "delete from dish_sold_out where day = :day and dish_id = :dish",
                                Map.of("day", day, "dish", dish));
                });
    }
}
