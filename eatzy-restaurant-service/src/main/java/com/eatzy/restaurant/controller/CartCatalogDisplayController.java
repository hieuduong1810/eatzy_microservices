package com.eatzy.restaurant.controller;

import com.eatzy.common.dto.CartCatalogBatch;
import com.eatzy.restaurant.repository.*;

import lombok.RequiredArgsConstructor;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/internal/restaurants/cart-display")
public class CartCatalogDisplayController {
    private final RestaurantRepository restaurants;
    private final DishRepository dishes;
    private final MenuOptionRepository options;

    @PostMapping
    @PreAuthorize("hasRole('INTERNAL_CART')")
    @Transactional(readOnly = true)
    public CartCatalogBatch display(@RequestBody CartCatalogBatch.Request request) {
        if (request == null) throw new IllegalArgumentException("Cart display IDs are required");
        return new CartCatalogBatch(
                request.restaurantIds().isEmpty()
                        ? List.of()
                        : restaurants.cartDisplay(request.restaurantIds()).stream()
                                .map(
                                        r ->
                                                new CartCatalogBatch.Restaurant(
                                                        r.getId(),
                                                        r.getName(),
                                                        r.getAddress(),
                                                        r.getImageUrl(),
                                                        r.getStatus()))
                                .toList(),
                request.dishIds().isEmpty()
                        ? List.of()
                        : dishes.cartDisplay(request.dishIds()).stream()
                                .map(
                                        d ->
                                                new CartCatalogBatch.Dish(
                                                        d.getId(),
                                                        d.getRestaurantId(),
                                                        d.getName(),
                                                        d.getPrice(),
                                                        d.getImageUrl()))
                                .toList(),
                request.optionIds().isEmpty()
                        ? List.of()
                        : options.cartDisplay(request.optionIds()).stream()
                                .map(
                                        o ->
                                                new CartCatalogBatch.Option(
                                                        o.getId(),
                                                        o.getDishId(),
                                                        o.getName(),
                                                        o.getPriceAdjustment()))
                                .toList());
    }
}
