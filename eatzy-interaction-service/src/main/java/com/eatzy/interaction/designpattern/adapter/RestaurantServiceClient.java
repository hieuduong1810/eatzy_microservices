package com.eatzy.interaction.designpattern.adapter;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.Map;

@FeignClient(name = "eatzy-restaurant-service")
public interface RestaurantServiceClient {
    @org.springframework.web.bind.annotation.PostMapping("/api/v1/internal/restaurants/display")
    java.util.List<com.eatzy.common.dto.RestaurantDisplay> getRestaurantDisplay(@org.springframework.web.bind.annotation.RequestBody java.util.List<Long> ids);

    @GetMapping("/api/v1/restaurants/{id}")
    Map<String, Object> getRestaurantById(@PathVariable("id") Long id);

    @GetMapping("/api/v1/restaurants/name/{name}")
    Map<String, Object> getRestaurantByName(@PathVariable("name") String name);

    /** What the caller can do at the store they own or work for. */
    @GetMapping("/api/v1/restaurants/my/access")
    com.eatzy.common.dto.StoreAccess getMyAccess();
}
