package com.eatzy.common.dto;

import java.math.BigDecimal;
import java.util.List;

public record OrderCatalogBatch(List<Restaurant> restaurants, List<Dish> dishes) {
    public record Request(List<Long> restaurantIds, List<Long> dishIds) {
        public Request {
            restaurantIds = OrderActorBatch.ids(restaurantIds, 100);
            dishIds = OrderActorBatch.ids(dishIds, 1000);
        }
    }

    public record Restaurant(
            Long id,
            String name,
            String slug,
            String address,
            String imageUrl,
            BigDecimal latitude,
            BigDecimal longitude) {}

    public record Dish(Long id, String name, BigDecimal price) {}
}
