package com.eatzy.common.dto;

import java.math.BigDecimal;
import java.util.*;

/** Private Order-service enrichment contract. Never expose through public display endpoints. */
public record OrderActorBatch(List<User> users, List<Driver> drivers) {
    public record Request(List<Long> userIds, List<Long> driverIds) {
        public Request {
            userIds = ids(userIds, 200);
            driverIds = ids(driverIds, 100);
        }
    }

    public record User(Long id, String name, String email, String phoneNumber) {}

    public record Driver(
            Long userId,
            String avatar,
            String vehicleType,
            String vehicleDetails,
            BigDecimal averageRating,
            Integer completedTrips,
            String vehicleLicensePlate,
            Long reservedOrderId,
            boolean active) {}

    public static List<Long> ids(List<Long> ids, int maximum) {
        if (ids == null) return List.of();
        if (ids.size() > maximum || ids.stream().anyMatch(id -> id == null || id <= 0))
            throw new IllegalArgumentException("Invalid or oversized order display ID batch");
        return List.copyOf(new LinkedHashSet<>(ids));
    }
}
