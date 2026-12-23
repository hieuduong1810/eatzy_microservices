package com.eatzy.order.controller;

import com.eatzy.common.dto.OrderActorBatch;
import com.eatzy.order.designpattern.adapter.AuthServiceClient;
import com.eatzy.order.repository.OrderRepository;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/** GPS recipient projection avoids the full order mapper and its unrelated remote calls. */
@RestController
@RequestMapping("/api/v1/internal/orders/driver")
public class DriverLocationTargetController {
    private final OrderRepository orders;
    private final AuthServiceClient auth;

    public DriverLocationTargetController(OrderRepository orders, AuthServiceClient auth) {
        this.orders = orders;
        this.auth = auth;
    }

    @GetMapping("/{driverId}/location-target")
    @PreAuthorize("hasRole('INTERNAL_COMMUNICATION')")
    public Map<String, Object> target(@PathVariable Long driverId) {
        if (driverId == null || driverId <= 0) return Map.of();
        try {
            var actors =
                    auth.orderDisplay(new OrderActorBatch.Request(List.of(), List.of(driverId)));
            if (actors == null || actors.drivers() == null || actors.drivers().size() != 1)
                return Map.of();
            var driver = actors.drivers().get(0);
            if (driver == null
                    || !driverId.equals(driver.userId())
                    || !driver.active()
                    || driver.reservedOrderId() == null) return Map.of();
            var order = orders.locationRecipient(driver.reservedOrderId(), driverId).orElse(null);
            if (order == null) return Map.of();
            var users =
                    auth.orderDisplay(
                            new OrderActorBatch.Request(List.of(order.getCustomerId()), List.of()));
            if (users == null || users.users() == null || users.users().size() != 1)
                throw unavailable();
            var customer = users.users().get(0);
            if (customer == null
                    || !order.getCustomerId().equals(customer.id())
                    || customer.email() == null
                    || customer.email().isBlank()) throw unavailable();
            return Map.of("orderId", order.getId(), "customerEmail", customer.email());
        } catch (RuntimeException failure) {
            throw unavailable();
        }
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "Location recipient unavailable");
    }
}
