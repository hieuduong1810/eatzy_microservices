package com.eatzy.restaurant.ops.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.eatzy.restaurant.ops.domain.DishIngredient;
import com.eatzy.restaurant.ops.domain.IngredientStock;
import com.eatzy.restaurant.ops.domain.StockTransaction;
import com.eatzy.restaurant.ops.repository.DishIngredientRepository;
import com.eatzy.restaurant.ops.repository.IngredientStockRepository;
import com.eatzy.restaurant.ops.repository.StockTransactionRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** Sự kiện đơn đã giao -> trừ nguyên liệu theo định mức, đúng một lần. Kho giả lập trong bộ nhớ. */
class OrderStatusStockListenerTest {
    private final DishIngredientRepository bom = mock(DishIngredientRepository.class);
    private final StockTransactionRepository txns = mock(StockTransactionRepository.class);
    private final IngredientStockRepository stocks = mock(IngredientStockRepository.class);
    private final List<StockTransaction> ledger = new ArrayList<>();
    private final Map<Long, IngredientStock> stock = new HashMap<>();
    private final OrderStatusStockListener listener =
            new OrderStatusStockListener(
                    new OpsService(null, null, null, null, bom, txns, stocks, null, null, null,
                            org.mockito.Mockito.mock(SoldOutLog.class), null));

    @BeforeEach
    void setup() {
        stock.put(1L, onHand(1L, "1000")); // đùi gà (g)
        stock.put(2L, onHand(2L, "10")); // hộp giấy (cái)
        when(bom.findByDishIdIn(any()))
                .thenAnswer(
                        inv -> {
                            Collection<Long> dishes = inv.getArgument(0);
                            return List.of(line(35L, 1L, "180", "0.03"), line(35L, 2L, "1", null), line(39L, 2L, "1", "0"))
                                    .stream().filter(l -> dishes.contains(l.getDishId())).toList();
                        });
        when(txns.save(any())).thenAnswer(inv -> { ledger.add(inv.getArgument(0)); return inv.getArgument(0); });
        when(txns.existsBySourceOrderIdAndType(any(), any()))
                .thenAnswer(inv -> ledger.stream().anyMatch(t -> t.getSourceOrderId().equals(inv.getArgument(0)) && t.getType() == inv.getArgument(1)));
        when(stocks.findById(any())).thenAnswer(inv -> Optional.ofNullable(stock.get(inv.<Long>getArgument(0))));
    }

    private static IngredientStock onHand(Long id, String qty) {
        return IngredientStock.builder().ingredientId(id).restaurantId(6L).onHandQty(new BigDecimal(qty)).build();
    }

    private static DishIngredient line(Long dish, Long ingredient, String qty, String waste) {
        var l = new DishIngredient();
        l.setDishId(dish);
        l.setIngredientId(ingredient);
        l.setQtyPerPortion(new BigDecimal(qty));
        l.setWastePct(waste == null ? null : new BigDecimal(waste));
        return l;
    }

    private static Map<String, Object> event(String status) {
        return Map.of("orderId", 900, "restaurantId", 6, "status", status, "ts", "2026-12-24T05:44:25Z",
                "items", List.of(Map.of("dishId", 35, "qty", 2), Map.of("dishId", 39, "qty", 1)));
    }

    @Test
    void deliveredOrderConsumesPortionsTimesRecipeIncludingWaste() {
        listener.onOrderStatus(event("DELIVERED"));
        assertThat(stock.get(1L).getOnHandQty()).isEqualByComparingTo("629.2"); // 1000 - 2*180*1,03
        assertThat(stock.get(2L).getOnHandQty()).isEqualByComparingTo("7"); // 10 - (2 + 1): cộng dồn giữa hai món
        assertThat(ledger).hasSize(2).allSatisfy(t -> {
            assertThat(t.getType()).isEqualTo(StockTransaction.Type.CONSUMPTION);
            assertThat(t.getSourceOrderId()).isEqualTo(900L);
            assertThat(t.getTs()).isEqualTo(Instant.parse("2026-12-24T05:44:25Z"));
        });
    }

    @Test
    void redeliveredEventDoesNotConsumeTwice() {
        listener.onOrderStatus(event("DELIVERED"));
        listener.onOrderStatus(event("DELIVERED"));
        assertThat(ledger).hasSize(2);
        assertThat(stock.get(1L).getOnHandQty()).isEqualByComparingTo("629.2");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PREPARING", "READY", "ARRIVED", "REJECTED"})
    void otherStatusesLeaveStockUntouched(String status) {
        listener.onOrderStatus(event(status));
        verifyNoInteractions(bom, txns, stocks);
    }

    @Test
    void infrastructureFailureReachesTheRetryHandlerInsteadOfBeingSwallowed() {
        doThrow(new IllegalStateException("database down")).when(bom).findByDishIdIn(any());
        assertThatThrownBy(() -> listener.onOrderStatus(event("DELIVERED"))).hasMessage("database down");
    }
}
