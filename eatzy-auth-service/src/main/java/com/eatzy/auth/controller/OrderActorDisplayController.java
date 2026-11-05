package com.eatzy.auth.controller;

import com.eatzy.auth.repository.*;
import com.eatzy.common.dto.OrderActorBatch;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/internal/auth/order-display")
public class OrderActorDisplayController {
    private final UserRepository users;
    private final DriverProfileRepository drivers;

    public OrderActorDisplayController(UserRepository users, DriverProfileRepository drivers) {
        this.users = users;
        this.drivers = drivers;
    }

    @PostMapping
    @PreAuthorize("hasRole('INTERNAL_ORDER')")
    @Transactional(readOnly = true)
    public OrderActorBatch display(@RequestBody OrderActorBatch.Request request) {
        if (request == null) throw new IllegalArgumentException("Order display IDs are required");
        return new OrderActorBatch(
                request.userIds().isEmpty()
                        ? List.of()
                        : users.orderDisplay(request.userIds()).stream()
                                .map(
                                        u ->
                                                new OrderActorBatch.User(
                                                        u.getId(),
                                                        u.getName(),
                                                        u.getEmail(),
                                                        u.getPhoneNumber()))
                                .toList(),
                request.driverIds().isEmpty()
                        ? List.of()
                        : drivers.orderDisplay(request.driverIds()).stream()
                                .map(
                                        d ->
                                                new OrderActorBatch.Driver(
                                                        d.getUserId(),
                                                        d.getAvatar(),
                                                        d.getVehicleType(),
                                                        d.getVehicleDetails(),
                                                        d.getAverageRating(),
                                                        d.getCompletedTrips(),
                                                        d.getVehicleLicensePlate(),
                                                        d.getReservedOrderId(),
                                                        Boolean.TRUE.equals(d.getUserActive())
                                                                && Boolean.TRUE.equals(
                                                                        d.getRoleActive())
                                                                && "DRIVER"
                                                                        .equalsIgnoreCase(
                                                                                d.getRoleName())
                                                                && java.util.Set.of(
                                                                                "AVAILABLE",
                                                                                "UNAVAILABLE")
                                                                        .contains(
                                                                                java.util.Objects
                                                                                        .toString(
                                                                                                d
                                                                                                        .getStatus(),
                                                                                                ""))))
                                .toList());
    }
}
