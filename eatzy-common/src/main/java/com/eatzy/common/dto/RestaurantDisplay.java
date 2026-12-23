package com.eatzy.common.dto;

import java.math.BigDecimal;
import java.util.List;

public record RestaurantDisplay(
        Long id,
        String name,
        String slug,
        String address,
        String description,
        BigDecimal averageRating,
        String avatarUrl,
        String status,
        List<Type> restaurantTypes) {
    public record Type(Long id, String name) {}
}
