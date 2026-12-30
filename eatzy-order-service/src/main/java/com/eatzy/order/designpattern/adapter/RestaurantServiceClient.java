package com.eatzy.order.designpattern.adapter;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.Map;

/** Adapter Pattern: Feign Client for communicating with Restaurant Service. */
@FeignClient(name = "eatzy-restaurant-service")
public interface RestaurantServiceClient {
    @org.springframework.web.bind.annotation.PostMapping(
            "/api/v1/internal/restaurants/order-display")
    com.eatzy.common.dto.OrderCatalogBatch orderDisplay(
            @org.springframework.web.bind.annotation.RequestBody
                    com.eatzy.common.dto.OrderCatalogBatch.Request request);

    @org.springframework.web.bind.annotation.PostMapping("/api/v1/restaurants/{restaurantId}/quote")
    Map<String, Object> quote(
            @PathVariable("restaurantId") Long restaurantId,
            @org.springframework.web.bind.annotation.RequestBody Map<String, Object> request);

    @GetMapping("/api/v1/restaurants/{restaurantId}")
    Map<String, Object> getRestaurantById(@PathVariable("restaurantId") Long restaurantId);

    @GetMapping("/api/v1/dishes/{dishId}")
    Map<String, Object> getDishById(@PathVariable("dishId") Long dishId);

    @GetMapping("/api/v1/menu-options/{menuOptionId}")
    Map<String, Object> getMenuOptionById(@PathVariable("menuOptionId") Long menuOptionId);

    /** What the caller can do at the store they work for. */
    @GetMapping("/api/v1/restaurants/my/access")
    com.eatzy.common.dto.StoreAccess getMyAccess();

    @GetMapping("/api/v1/restaurants/my-restaurant")
    Map<String, Object> getMyRestaurant();
}
