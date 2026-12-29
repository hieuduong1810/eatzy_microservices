package com.eatzy.order.controller;

import com.eatzy.order.repository.OrderItemRepository;
import com.eatzy.order.repository.OrderRepository;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/v1/internal/orders/restaurant")
public class MenuSalesController {
    public record DishSales(Long dishId, long quantity, BigDecimal revenue) {}

    public record DeliveredCount(Long restaurantId, long orders) {}

    private final OrderItemRepository items;
    private final OrderRepository orders;

    public MenuSalesController(OrderItemRepository items, OrderRepository orders) {
        this.items = items;
        this.orders = orders;
    }

    @GetMapping("/delivered-counts")
    @PreAuthorize("hasRole('INTERNAL_RESTAURANT')")
    public List<DeliveredCount> deliveredCounts() {
        return orders.deliveredCounts().stream()
                .map(r -> new DeliveredCount(r.getRestaurantId(), r.getOrders()))
                .toList();
    }

    @GetMapping("/{id}/dish-sales")
    @PreAuthorize("hasRole('INTERNAL_RESTAURANT')")
    public List<DishSales> sales(@PathVariable Long id) {
        return items.dishSales(id).stream()
                .map(r -> new DishSales(r.getDishId(), r.getQuantity(), r.getRevenue()))
                .toList();
    }
}
