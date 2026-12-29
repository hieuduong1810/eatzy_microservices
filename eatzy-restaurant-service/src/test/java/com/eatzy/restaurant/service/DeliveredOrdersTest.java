package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.eatzy.restaurant.client.OrderServiceClient;

import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

class DeliveredOrdersTest {
    final OrderServiceClient orders = mock(OrderServiceClient.class);
    final AtomicLong now = new AtomicLong();
    final DeliveredOrders counts = new DeliveredOrders(orders, now::get);

    @Test
    void asksOnceAMinuteAndKeepsTheLastNumbersWhileTheOrderServiceIsAway() {
        when(orders.deliveredCounts())
                .thenReturn(List.of(new OrderServiceClient.DeliveredCount(7L, 12)))
                .thenThrow(new IllegalStateException("away"));
        assertThat(counts.byRestaurant()).isEqualTo(Map.of(7L, 12L));
        counts.byRestaurant();
        verify(orders, times(1)).deliveredCounts();
        now.set(61_000_000_000L);
        assertThat(counts.byRestaurant()).isEqualTo(Map.of(7L, 12L));
        verify(orders, times(2)).deliveredCounts();
    }

    @Test
    void thereIsNoNumberBeforeTheFirstAnswer() {
        when(orders.deliveredCounts()).thenThrow(new IllegalStateException("away"));
        assertThat(counts.byRestaurant()).isNull();
        assertThat(counts.byRestaurant()).isNull();
        verify(orders, times(1)).deliveredCounts();
    }
}
