package com.eatzy.common.dto;

import java.math.BigDecimal;
import java.util.List;

/** Private cart display only. Checkout must obtain a fresh validated menu quote. */
public record CartCatalogBatch(
        List<Restaurant> restaurants, List<Dish> dishes, List<Option> options) {
    public record Request(List<Long> restaurantIds, List<Long> dishIds, List<Long> optionIds) {
        public Request {
            restaurantIds = OrderActorBatch.ids(restaurantIds, 100);
            dishIds = OrderActorBatch.ids(dishIds, 1000);
            optionIds = OrderActorBatch.ids(optionIds, 5000);
        }
    }

    public record Restaurant(
            Long id, String name, String address, String imageUrl, String status) {}

    public record Dish(
            Long id, Long restaurantId, String name, BigDecimal price, String imageUrl) {}

    public record Option(Long id, Long dishId, String name, BigDecimal priceAdjustment) {}
}
