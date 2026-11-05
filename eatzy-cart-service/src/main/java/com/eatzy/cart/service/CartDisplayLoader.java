package com.eatzy.cart.service;

import com.eatzy.cart.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.common.dto.CartCatalogBatch;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.util.concurrent.Semaphore;

/** One bounded catalog RPC per cart batch, outside SQL. Errors must never become free prices. */
@Component
@RequiredArgsConstructor
public class CartDisplayLoader {
    private final RestaurantServiceClient restaurant;
    private final Semaphore permits = new Semaphore(16);

    public CartCatalogBatch load(CartCatalogBatch.Request request) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Cart display must run outside SQL");
        if (!permits.tryAcquire()) throw unavailable();
        try {
            var value = restaurant.cartDisplay(request);
            if (value == null) throw unavailable();
            return value;
        } catch (RuntimeException failure) {
            throw unavailable();
        } finally {
            permits.release();
        }
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "Cart catalog is unavailable; retry shortly");
    }
}
