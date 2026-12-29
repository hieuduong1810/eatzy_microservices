package com.eatzy.restaurant.ops.service;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * How many portions the ingredients in stock still allow. What orders on the way will use is already
 * taken off. A dish without a recipe, or whose ingredients were never received or counted, has no limit.
 */
@Service
public class CookablePortions {
    private record Line(long dishId, long ingredientId, BigDecimal perPortion) {}

    private static final String PER_PORTION = "b.qty_per_portion * (1 + coalesce(b.waste_pct, 0))";

    private final NamedParameterJdbcTemplate jdbc;

    public CookablePortions(javax.sql.DataSource source) {
        this.jdbc = new NamedParameterJdbcTemplate(source);
    }

    /** By dish id. A dish that is missing has no limit. */
    public Map<Long, Integer> of(Collection<Long> dishIds) {
        List<Line> recipes = recipes(dishIds);
        Map<Long, BigDecimal> left = left(recipes);
        Map<Long, Integer> portions = new HashMap<>();
        for (Line line : recipes) {
            BigDecimal most =
                    left.get(line.ingredientId())
                            .max(BigDecimal.ZERO)
                            .divide(line.perPortion(), 0, RoundingMode.FLOOR)
                            .min(BigDecimal.valueOf(Integer.MAX_VALUE));
            portions.merge(line.dishId(), most.intValue(), Math::min);
        }
        return portions;
    }

    /** Whether everything in one order can be cooked, dishes that share an ingredient included. */
    public boolean cover(Map<Long, Integer> quantities) {
        List<Line> recipes = recipes(quantities.keySet());
        Map<Long, BigDecimal> need = new HashMap<>();
        for (Line line : recipes)
            need.merge(
                    line.ingredientId(),
                    line.perPortion().multiply(BigDecimal.valueOf(quantities.get(line.dishId()))),
                    BigDecimal::add);
        Map<Long, BigDecimal> left = left(recipes);
        return need.entrySet().stream().allMatch(e -> e.getValue().compareTo(left.get(e.getKey())) <= 0);
    }

    public List<Long> ingredientsOf(Collection<Long> dishIds) {
        return recipes(dishIds).stream().map(Line::ingredientId).distinct().sorted().toList();
    }

    /** Makes orders for the same ingredients wait for each other. Call it before anything else is read. */
    public void lock(List<Long> ingredientIds) {
        if (ingredientIds.isEmpty()) return;
        jdbc.queryForList(
                "select ingredient_id from ingredient_stock where ingredient_id in (:ids) order by"
                        + " ingredient_id for update",
                Map.of("ids", ingredientIds),
                Long.class);
    }

    private List<Line> recipes(Collection<Long> dishIds) {
        if (dishIds.isEmpty()) return List.of();
        return jdbc.query(
                "select b.dish_id, b.ingredient_id, " + PER_PORTION + " as per_portion"
                        + """
                         from dish_ingredients b
                         join ingredients i on i.id = b.ingredient_id
                         join ingredient_stock s on s.ingredient_id = b.ingredient_id
                        where b.dish_id in (:ids) and b.qty_per_portion > 0
                          and (i.active is null or i.active = true) and s.on_hand_qty is not null
                          and exists (select 1 from stock_transactions t
                                      where t.restaurant_id = i.restaurant_id and t.ingredient_id = b.ingredient_id
                                        and t.type in ('RECEIPT', 'STOCKTAKE', 'ADJUST'))
                        """,
                Map.of("ids", dishIds),
                (row, n) -> new Line(row.getLong(1), row.getLong(2), row.getBigDecimal(3)));
    }

    private Map<Long, BigDecimal> left(List<Line> recipes) {
        if (recipes.isEmpty()) return Map.of();
        var ids = Map.of("ids", recipes.stream().map(Line::ingredientId).distinct().toList());
        Map<Long, BigDecimal> left = new HashMap<>();
        jdbc.query(
                "select ingredient_id, on_hand_qty from ingredient_stock where ingredient_id in (:ids)",
                ids,
                row -> {
                    left.put(row.getLong(1), row.getBigDecimal(2));
                });
        // The stock itself only goes down when an order is delivered
        jdbc.query(
                "select b.ingredient_id, sum(ri.quantity * " + PER_PORTION + ")"
                        + """
                         from stock_reservations r
                         join stock_reservation_items ri on ri.order_id = r.order_id
                         join dish_ingredients b on b.dish_id = ri.dish_id
                        where r.state = 'RESERVED' and b.ingredient_id in (:ids)
                        group by b.ingredient_id
                        """,
                ids,
                row -> {
                    left.merge(row.getLong(1), row.getBigDecimal(2).negate(), BigDecimal::add);
                });
        return left;
    }
}
