package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.restaurant.client.*;
import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.repository.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

class RestaurantReportServiceTest {
    RestaurantRepository restaurants = mock(RestaurantRepository.class);
    DishRepository dishes = mock(DishRepository.class);
    OrderServiceClient orders = mock(OrderServiceClient.class);
    InteractionServiceClient interaction = mock(InteractionServiceClient.class);
    RestaurantReportService service =
            new RestaurantReportService(restaurants, dishes, orders, interaction);

    @Test
    void failedReviewDependencyCannotProduceAnEmptySuccessfulReport() {
        when(restaurants.existsById(1L)).thenReturn(true);
        when(interaction.statistics(1L, null, null))
                .thenThrow(new IllegalStateException("offline"));
        assertThatThrownBy(() -> service.getReviewReport(1L))
                .isInstanceOf(IllegalStateException.class);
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
        verify(orders, never()).getOrdersByRestaurantAndDateRange(any(), any(), any());
        verifyNoInteractions(interaction);
    }
}
