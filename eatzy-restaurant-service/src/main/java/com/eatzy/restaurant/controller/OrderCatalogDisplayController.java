package com.eatzy.restaurant.controller;

import com.eatzy.common.dto.OrderCatalogBatch;
import com.eatzy.restaurant.repository.*;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/internal/restaurants/order-display")
public class OrderCatalogDisplayController {
    private final RestaurantRepository restaurants;
    private final DishRepository dishes;

    public OrderCatalogDisplayController(RestaurantRepository restaurants, DishRepository dishes) {
        this.restaurants = restaurants;
        this.dishes = dishes;
    }

    @PostMapping
    @PreAuthorize("hasRole('INTERNAL_ORDER')")
    @Transactional(readOnly = true)
    public OrderCatalogBatch display(@RequestBody OrderCatalogBatch.Request request) {
        if (request == null) throw new IllegalArgumentException("Order display IDs are required");
        return new OrderCatalogBatch(
                request.restaurantIds().isEmpty()
                        ? List.of()
                        : restaurants.orderDisplay(request.restaurantIds()).stream()
                                .map(
                                        r ->
                                                new OrderCatalogBatch.Restaurant(
                                                        r.getId(),
                                                        r.getName(),
                                                        r.getSlug(),
                                                        r.getAddress(),
                                                        r.getImageUrl(),
                                                        r.getLatitude(),
                                                        r.getLongitude()))
                                .toList(),
                request.dishIds().isEmpty()
                        ? List.of()
                        : dishes.orderDisplay(request.dishIds()).stream()
                                .map(
                                        d ->
                                                new OrderCatalogBatch.Dish(
                                                        d.getId(), d.getName(), d.getPrice()))
                                .toList());
    }
}
