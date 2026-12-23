package com.eatzy.order.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.order.domain.*;
import com.eatzy.order.repository.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

class OrderReportReaderTest {
    OrderRepository orders = mock(OrderRepository.class);
    OrderEarningsSummaryRepository earnings = mock(OrderEarningsSummaryRepository.class);
    OrderReportReader reader = new OrderReportReader(orders, earnings);
    Instant start = Instant.parse("2026-10-01T00:00:00Z"), end = start.plusSeconds(86400);

    @Test
    void invalidOrUnboundedRangesNeverReachDatabase() {
        assertThatThrownBy(() -> reader.read(1L, null, null)).hasMessageContaining("31 days");
        assertThatThrownBy(() -> reader.read(1L, start, start.plusSeconds(86400L * 32)))
                .hasMessageContaining("31 days");
        verifyNoInteractions(orders, earnings);
    }

    @Test
    void oversizedReportIsRejectedRatherThanSilentlyTruncated() {
        when(orders.findByRestaurantIdAndCreatedAtBetweenOrderByCreatedAtDesc(
                        any(), any(), any(), any()))
                .thenReturn(Collections.nCopies(501, new Order()));
        assertThatThrownBy(() -> reader.read(1L, start, end)).hasMessageContaining("500 orders");
        verifyNoInteractions(earnings);
    }

    @Test
    void reportUsesHistoricalSnapshotsAndOneBatchOfEarnings() {
        var o =
                Order.builder()
                        .id(1L)
                        .customerId(2L)
                        .customerNameSnapshot("Historical name")
                        .restaurantEarningSnapshot(BigDecimal.TEN)
                        .orderItems(List.of())
                        .build();
        when(orders.findByRestaurantIdAndCreatedAtBetweenOrderByCreatedAtDesc(
                        any(), any(), any(), any()))
                .thenReturn(List.of(o));
        when(earnings.findByOrderIdIn(List.of(1L))).thenReturn(List.of());
        var result = reader.read(1L, start, end);
        assertThat(result.get(0).getCustomer().getName()).isEqualTo("Historical name");
        assertThat(result.get(0).getRestaurantNetEarning()).isEqualByComparingTo("10");
        verify(earnings, times(1)).findByOrderIdIn(List.of(1L));
    }
}
