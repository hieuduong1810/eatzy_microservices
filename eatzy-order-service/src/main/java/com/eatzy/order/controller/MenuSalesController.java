package com.eatzy.order.controller;

import com.eatzy.order.repository.OrderItemRepository;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/v1/internal/orders/restaurant")
public class MenuSalesController {
    public record DishSales(Long dishId, long quantity, BigDecimal revenue) {}

    private final OrderItemRepository items;

    public MenuSalesController(OrderItemRepository items) {
        this.items = items;
    }

    @GetMapping("/{id}/dish-sales")
    @PreAuthorize("hasRole('INTERNAL_RESTAURANT')")
    public List<DishSales> sales(@PathVariable Long id) {
        return items.dishSales(id).stream()
                .map(r -> new DishSales(r.getDishId(), r.getQuantity(), r.getRevenue()))
                .toList();
    }
}
