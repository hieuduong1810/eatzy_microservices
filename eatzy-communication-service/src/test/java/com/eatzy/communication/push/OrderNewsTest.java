package com.eatzy.communication.push;

import static org.assertj.core.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class OrderNewsTest {
    static OrderNews.Change change(String action, String previous, String status) {
        return new OrderNews.Change(7, action, previous, status, "Phở Lý", "An", new BigDecimal("125000.00"), false);
    }

    @Test
    void newOrderIsNewsForTheRestaurantOnly() {
        var created = change(null, null, "PENDING");
        assertThat(OrderNews.forRestaurant(created).body()).isEqualTo("125.000đ. Waiting for your confirmation.");
        assertThat(OrderNews.forCustomer(created)).isNull();
        assertThat(OrderNews.forDriver(created)).isNull();
    }

    @Test
    void customerHearsThatTheTransferArrived() {
        var paid = new OrderNews.Change(7, null, null, "PENDING", "Phở Lý", null, BigDecimal.TEN, true);
        assertThat(OrderNews.forCustomer(paid).title()).isEqualTo("Payment received");
    }

    @Test
    void onlyTheDriverHearsOfAnOfferAlsoWhenTheFoodIsReady() {
        for (String status : new String[] {"PREPARING", "READY"}) {
            var offer = change("RESERVE_DRIVER", status, status);
            assertThat(OrderNews.forDriver(offer).id()).isEqualTo("offer-7");
            assertThat(OrderNews.forCustomer(offer)).isNull();
            assertThat(OrderNews.forRestaurant(offer)).isNull();
        }
    }

    @Test
    void anAnsweredOrMissedOfferIsNoNewsForTheDriver() {
        assertThat(OrderNews.forDriver(change("ACCEPT_DRIVER", "PREPARING", "DRIVER_ASSIGNED"))).isNull();
        assertThat(OrderNews.forDriver(change("ACCEPT_DRIVER", "READY", "READY"))).isNull();
        assertThat(OrderNews.forDriver(change("TIMEOUT_DRIVER", "PREPARING", "PREPARING"))).isNull();
    }

    @Test
    void cancellationIsToldThoughItsEventHasNoNewStatus() {
        var cancelled = change("CANCEL", "REJECTED", "REJECTED");
        assertThat(OrderNews.forCustomer(cancelled).title()).isEqualTo("Order cancelled");
        assertThat(OrderNews.forDriver(cancelled).title()).isEqualTo("Order cancelled");
    }
}
