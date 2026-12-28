package com.eatzy.order.mapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.eatzy.order.domain.Order;
import com.eatzy.order.domain.OrderEarningsSummary;
import com.eatzy.order.service.OrderEnrichmentExecutor;
import com.eatzy.order.service.OrderReadBatchReader;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OrderEarningDisplayTest {
    private final OrderEnrichmentExecutor display = mock(OrderEnrichmentExecutor.class);
    private final OrderMapper mapper = new OrderMapper(null, null, null, null, null, display,
            new com.eatzy.order.service.OrderTimeouts(key -> java.util.Map.of("configValue", "45"), 15, 30, 30));

    private Order order() {
        when(display.resolve(any())).thenReturn(Map.of());
        var order = new Order();
        order.setId(66L);
        order.setSubtotal(new BigDecimal("35000.00"));
        order.setDeliveryFee(new BigDecimal("18000.00"));
        order.setDriverEarningSnapshot(new BigDecimal("15300.00"));
        order.setRestaurantEarningSnapshot(new BigDecimal("28000.00"));
        return order;
    }

    @Test
    void activeOrderExposesFrozenEarningsWithoutLookingUpCurrentCommission() {
        var result = mapper.toBatchDTOs(new OrderReadBatchReader.Batch(List.of(order()), Map.of())).get(0);
        assertThat(result.getDriverNetEarning()).isEqualByComparingTo("15300.00");
        assertThat(result.getDriverCommissionAmount()).isEqualByComparingTo("2700.00");
        assertThat(result.getRestaurantNetEarning()).isEqualByComparingTo("28000.00");
        assertThat(result.getRestaurantCommissionAmount()).isEqualByComparingTo("7000.00");
        verify(display).resolve(Map.of());
    }

    @Test
    void settlementSummaryTakesPrecedenceAndLegacyNullSnapshotStaysUnknown() {
        var order = order();
        var summary = new OrderEarningsSummary();
        summary.setDriverNetEarning(new BigDecimal("15300.00"));
        var settled = mapper.toBatchDTOs(new OrderReadBatchReader.Batch(List.of(order), Map.of(66L, summary))).get(0);
        assertThat(settled.getDriverNetEarning()).isEqualByComparingTo("15300.00");
        order.setDriverEarningSnapshot(null);
        order.setRestaurantEarningSnapshot(null);
        var legacy = mapper.toBatchDTOs(new OrderReadBatchReader.Batch(List.of(order), Map.of())).get(0);
        assertThat(legacy.getDriverNetEarning()).isNull();
        assertThat(legacy.getRestaurantNetEarning()).isNull();
    }
}
