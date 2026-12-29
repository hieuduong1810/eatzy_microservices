package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.dto.ReviewStatistics;
import com.eatzy.restaurant.client.*;
import com.eatzy.restaurant.client.dto.OrderClientDTO;
import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.repository.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

class RestaurantReportServiceTest {
    RestaurantRepository restaurants = mock(RestaurantRepository.class);
    DishRepository dishes = mock(DishRepository.class);
    OrderServiceClient orders = mock(OrderServiceClient.class);
    InteractionServiceClient interaction = mock(InteractionServiceClient.class);
    RestaurantReportService service =
            new RestaurantReportService(restaurants, dishes, orders, interaction,
                    mock(com.eatzy.restaurant.ops.service.CookablePortions.class));

    @Test
    void failedReviewDependencyCannotProduceAnEmptySuccessfulReport() {
        when(restaurants.existsById(1L)).thenReturn(true);
        when(interaction.statistics(1L, null, null))
                .thenThrow(new IllegalStateException("offline"));
        assertThatThrownBy(() -> service.getReviewReport(1L))
                .isInstanceOf(IllegalStateException.class);
    }

    private static List<OrderClientDTO> page(long firstId, int size) {
        List<OrderClientDTO> rows = new ArrayList<>();
        for (long id = firstId; id > firstId - size; id--) {
            var order = new OrderClientDTO();
            order.setId(id);
            order.setOrderStatus("DELIVERED");
            order.setSubtotal(BigDecimal.TEN);
            order.setRestaurantNetEarning(BigDecimal.ONE);
            order.setCreatedAt(START.plusSeconds(id));
            rows.add(order);
        }
        return rows;
    }

    private static final Instant START = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant END = START.plusSeconds(86400);

    @Test
    void fullReportCountsEveryOrderAcrossPages() throws Exception {
        when(restaurants.existsById(1L)).thenReturn(true);
        when(interaction.statistics(1L, START, END))
                .thenReturn(new ReviewStatistics(0, BigDecimal.ZERO, 0, 0, 0, 0, 0, 0));
        when(orders.getReportPage(1L, START, END, null)).thenReturn(page(1200, 500));
        when(orders.getReportPage(1L, START, END, 701L)).thenReturn(page(700, 500));
        when(orders.getReportPage(1L, START, END, 201L)).thenReturn(page(200, 200));
        var report = service.getFullReport(1L, START, END);
        assertThat(report.getTotalOrders()).isEqualTo(1200);
        assertThat(report.getTotalRevenue()).isEqualByComparingTo("12000");
        assertThat(report.getNetRevenue()).isEqualByComparingTo("1200");
    }

    @Test
    void revenueAfterMidnightBelongsToTheVietnamDay() throws Exception {
        var start = Instant.parse("2026-12-06T17:00:00Z"); // 07/12 00:00 in Vietnam
        var end = Instant.parse("2026-12-08T16:59:59Z"); // 08/12 23:59 in Vietnam
        var lateNight = page(1, 1).get(0);
        lateNight.setCreatedAt(Instant.parse("2026-12-07T18:30:00Z")); // 08/12 01:30 in Vietnam
        when(restaurants.existsById(1L)).thenReturn(true);
        when(orders.getReportPage(1L, start, end, null)).thenReturn(new ArrayList<>(List.of(lateNight)));
        var days = service.getRevenueReport(1L, start, end);
        assertThat(days).extracting(d -> d.getDate().toString()).containsExactly("2026-12-07", "2026-12-08");
        assertThat(days.get(0).getTotalOrders()).isZero();
        assertThat(days.get(1).getTotalOrders()).isEqualTo(1);
    }

    @Test
    void reportBeyondThePageLimitIsRejectedRatherThanTruncated() {
        when(restaurants.existsById(1L)).thenReturn(true);
        when(orders.getReportPage(any(), any(), any(), any())).thenReturn(page(500, 500));
        assertThatThrownBy(() -> service.getOrdersReport(1L, START, END))
                .hasMessageContaining("10000 orders");
        verify(orders, times(RestaurantReportService.MAX_REPORT_PAGES))
                .getReportPage(any(), any(), any(), any());
    }

    @Test
    void menuUsesAggregatedSalesAndMarksUnsupportedMetricsUnavailable() throws Exception {
        when(restaurants.existsById(1L)).thenReturn(true);
        when(orders.dishSales(1L))
                .thenReturn(List.of(new OrderServiceClient.DishSales(2L, 3, new BigDecimal("60"))));
        when(dishes.findByRestaurantId(1L))
                .thenReturn(
                        List.of(
                                Dish.builder()
                                        .id(2L)
                                        .name("Dish")
                                        .availabilityQuantity(2)
                                        .price(BigDecimal.TEN)
                                        .build()));
        var result = service.getMenuReport(1L);
        var item = result.getTopSellingDishes().get(0);
        assertThat(item.getTotalOrdered()).isEqualTo(3);
        assertThat(item.getTotalRevenue()).isEqualByComparingTo("60");
        assertThat(item.getTrend()).isNull();
        assertThat(item.getAverageRating()).isNull();
        verify(orders, never()).getReportPage(any(), any(), any(), any());
        verifyNoInteractions(interaction);
    }
}
