package com.eatzy.order.designpattern.adapter;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@FeignClient(name = "eatzy-restaurant-service", contextId = "stockSaga")
public interface StockServiceClient {
    @PostMapping("/api/v1/internal/stock/{id}/reserve")
    Map<String, Object> reserve(
            @PathVariable("id") Long id, @RequestBody Map<String, Object> request);

    @PostMapping("/api/v1/internal/stock/{id}/release")
    Map<String, Object> release(@PathVariable("id") Long id);

    @PostMapping("/api/v1/internal/stock/{id}/consume")
    Map<String, Object> consume(@PathVariable("id") Long id);
}
