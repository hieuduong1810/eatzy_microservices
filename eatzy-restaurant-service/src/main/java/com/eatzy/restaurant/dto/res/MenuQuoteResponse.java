package com.eatzy.restaurant.dto.res;

import java.math.BigDecimal;
import java.util.List;

public record MenuQuoteResponse(List<Item> items, BigDecimal totalAmount) {
    public record Item(Long dishId, String dishName, BigDecimal price, Integer quantity, String imageUrl,
                       List<Option> options) {}
    public record Option(Long id, String name, BigDecimal priceAdjustment) {}
}
