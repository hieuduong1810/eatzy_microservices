package com.eatzy.restaurant.controller;

import com.eatzy.common.dto.RestaurantDisplay;
import com.eatzy.restaurant.repository.RestaurantRepository;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/internal/restaurants/display")
public class RestaurantDisplayController {
    private final RestaurantRepository restaurants;

    public RestaurantDisplayController(RestaurantRepository restaurants) {
        this.restaurants = restaurants;
    }

    @PostMapping
    @PreAuthorize("hasRole('INTERNAL_INTERACTION')")
    @Transactional(readOnly = true)
    public List<RestaurantDisplay> display(@RequestBody List<Long> ids) {
        if (ids == null || ids.size() > 100 || ids.stream().anyMatch(id -> id == null || id <= 0))
            throw new IllegalArgumentException("Provide at most 100 valid restaurant IDs");
        if (ids.isEmpty()) return List.of();
        return restaurants.findAllById(new HashSet<>(ids)).stream()
                .map(
                        r ->
                                new RestaurantDisplay(
                                        r.getId(),
                                        r.getName(),
                                        r.getSlug(),
                                        r.getAddress(),
                                        r.getDescription(),
                                        r.getAverageRating(),
                                        r.getAvatarUrl(),
                                        r.getStatus(),
                                        r.getRestaurantTypes().stream()
                                                .map(
                                                        t ->
                                                                new RestaurantDisplay.Type(
                                                                        t.getId(), t.getName()))
                                                .toList()))
                .toList();
    }
}
