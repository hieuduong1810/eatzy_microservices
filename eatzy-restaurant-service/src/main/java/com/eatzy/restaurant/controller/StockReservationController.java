package com.eatzy.restaurant.controller;

import com.eatzy.restaurant.service.StockReservationService;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/internal/stock")
@PreAuthorize("hasRole('INTERNAL_ORDER')")
public class StockReservationController {
    private final StockReservationService service;

    public StockReservationController(StockReservationService service) {
        this.service = service;
    }

    @PostMapping("/{orderId}/reserve")
    public Map<String, Object> reserve(
            @PathVariable Long orderId, @RequestBody StockReservationService.Request request) {
        return service.reserve(orderId, request);
    }

    @PostMapping("/{orderId}/release")
    public Map<String, Object> release(@PathVariable Long orderId) {
        return service.release(orderId);
    }

    @PostMapping("/{orderId}/consume")
    public Map<String, Object> consume(@PathVariable Long orderId) {
        return service.consume(orderId);
    }
}
