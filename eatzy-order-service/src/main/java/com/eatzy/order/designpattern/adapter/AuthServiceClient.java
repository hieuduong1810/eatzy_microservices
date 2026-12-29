package com.eatzy.order.designpattern.adapter;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Adapter Pattern: Feign Client for communicating with Auth Service. RestResponseDecoder in
 * eatzy-common auto-unwraps RestResponse{statusCode, data, message}, so Feign methods can declare
 * their actual return types directly.
 */
@FeignClient(name = "eatzy-auth-service")
public interface AuthServiceClient {
    @PostMapping("/api/v1/internal/auth/order-display")
    com.eatzy.common.dto.OrderActorBatch orderDisplay(
            @RequestBody com.eatzy.common.dto.OrderActorBatch.Request request);

    @GetMapping("/api/v1/users/internal/{userId}")
    Map<String, Object> getUserById(@PathVariable("userId") Long userId);

    @GetMapping("/api/v1/users/internal/email/{email}")
    Map<String, Object> getUserByEmail(@PathVariable("email") String email);

    @GetMapping("/api/v1/driver-profiles/internal/user/{userId}")
    Map<String, Object> getDriverProfileByUserId(@PathVariable("userId") Long userId);

    @GetMapping("/api/v1/driver-profiles/internal/count")
    long countDriversByStatus(@RequestParam("status") String status);

    /**
     * Validate driver IDs against SQL business rules (status = AVAILABLE, COD limit check).
     * RestResponseDecoder auto-unwraps the RestResponse wrapper from auth-service.
     */
    @PostMapping("/api/v1/driver-profiles/internal/validate-drivers")
    List<Long> validateDriversByIds(
            @RequestBody List<Long> userIds,
            @RequestParam(value = "minCodLimit", required = false) BigDecimal minCodLimit);

    @PutMapping("/api/v1/driver-profiles/internal/{userId}/reservation")
    Boolean reserveDriver(
            @PathVariable("userId") Long userId, @RequestParam("orderId") Long orderId);

    @org.springframework.web.bind.annotation.DeleteMapping(
            "/api/v1/driver-profiles/internal/{userId}/reservation")
    void releaseDriver(@PathVariable("userId") Long userId, @RequestParam("orderId") Long orderId);

    /** With {@code goOffline} the driver gets no more orders until they go online again. */
    @org.springframework.web.bind.annotation.DeleteMapping(
            "/api/v1/driver-profiles/internal/{userId}/reservation")
    void releaseDriver(
            @PathVariable("userId") Long userId,
            @RequestParam("orderId") Long orderId,
            @RequestParam("goOffline") boolean goOffline);

    @PutMapping("/api/v1/driver-profiles/internal/{userId}/completed-trip")
    void completeDriverTrip(
            @PathVariable("userId") Long userId, @RequestParam("orderId") Long orderId);
}
