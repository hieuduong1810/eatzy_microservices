package com.eatzy.cart.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.cart.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.common.dto.CartCatalogBatch;

import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.*;

class CartDisplayLoaderTest {
    CartCatalogBatch.Request request() {
        return new CartCatalogBatch.Request(List.of(), List.of(), List.of());
    }

    @Test
    void onlySixteenRemoteCallsCanBeInFlight() throws Exception {
        var remote = mock(RestaurantServiceClient.class);
        var loader = new CartDisplayLoader(remote);
        var entered = new CountDownLatch(16);
        var release = new CountDownLatch(1);
        when(remote.cartDisplay(any()))
                .thenAnswer(
                        inv -> {
                            entered.countDown();
                            if (!release.await(5, TimeUnit.SECONDS))
                                throw new IllegalStateException("Fixture release timed out");
                            return new CartCatalogBatch(List.of(), List.of(), List.of());
                        });
        var threads = Executors.newFixedThreadPool(16);
        var futures = new ArrayList<Future<CartCatalogBatch>>();
        try {
            for (int i = 0; i < 16; i++) futures.add(threads.submit(() -> loader.load(request())));
            assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
            long start = System.nanoTime();
            assertThatThrownBy(() -> loader.load(request())).hasMessageContaining("503");
            assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(1000);
            verify(remote, times(16)).cartDisplay(any());
            release.countDown();
            for (var future : futures) assertThat(future.get(2, TimeUnit.SECONDS)).isNotNull();
            assertThat(loader.load(request())).isNotNull();
        } finally {
            release.countDown();
            threads.shutdownNow();
        }
    }

    @Test
    void failedRequestReleasesItsPermitAndSanitizesUpstreamDetails() {
        var remote = mock(RestaurantServiceClient.class);
        var loader = new CartDisplayLoader(remote);
        when(remote.cartDisplay(any()))
                .thenThrow(new IllegalStateException("SYNTHETIC_PRIVATE_DETAIL"));
        for (int i = 0; i < 20; i++)
            assertThatThrownBy(() -> loader.load(request()))
                    .hasMessageContaining("503")
                    .hasMessageNotContaining("SYNTHETIC_PRIVATE_DETAIL");
        verify(remote, times(20)).cartDisplay(any());
    }

    @Test
    void activeSqlTransactionMakesNoRemoteCall() {
        var remote = mock(RestaurantServiceClient.class);
        var loader = new CartDisplayLoader(remote);
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setActualTransactionActive(true);
        try {
            assertThatIllegalStateException().isThrownBy(() -> loader.load(request()));
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .setActualTransactionActive(false);
        }
        verifyNoInteractions(remote);
    }
}
