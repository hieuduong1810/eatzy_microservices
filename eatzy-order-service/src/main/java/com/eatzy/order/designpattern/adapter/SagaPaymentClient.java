package com.eatzy.order.designpattern.adapter;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@FeignClient(name = "eatzy-payment-service", contextId = "sagaPayment")
public interface SagaPaymentClient {
    @PostMapping("/api/v1/internal/payment/operations/{key}")
    Map<String, Object> execute(
            @PathVariable("key") String key, @RequestBody Map<String, Object> command);

    @GetMapping("/api/v1/internal/payment/orders/{id}")
    Map<String, Object> state(@PathVariable("id") Long orderId);
}
