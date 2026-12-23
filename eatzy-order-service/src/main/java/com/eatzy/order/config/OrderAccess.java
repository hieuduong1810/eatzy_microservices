package com.eatzy.order.config;

import com.eatzy.common.util.SecurityUtils;
import com.eatzy.order.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.order.repository.OrderRepository;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Component("orderAccess")
public class OrderAccess {
    private final OrderRepository orders;
    private final RestaurantServiceClient restaurants;

    public OrderAccess(OrderRepository orders, RestaurantServiceClient restaurants) {
        this.orders = orders;
        this.restaurants = restaurants;
    }

    public boolean admin() {
        return role("ADMIN");
    }

    public boolean role(String role) {
        var a = SecurityContextHolder.getContext().getAuthentication();
        return a != null
                && a.isAuthenticated()
                && a.getAuthorities().stream()
                        .anyMatch(x -> x.getAuthority().equals("ROLE_" + role));
    }

    private Long caller() {
        try {
            return SecurityUtils.getCurrentUserId();
        } catch (Exception e) {
            return null;
        }
    }

    public boolean self(Long id) {
        return admin() || id != null && Objects.equals(id, caller());
    }

    public boolean restaurant(Long id) {
        if (admin()) return true;
        if (!role("RESTAURANT")) return false;
        try {
            var restaurant = restaurants.getRestaurantById(id);
            return restaurant != null
                    && restaurant.get("ownerId") != null
                    && Objects.equals(
                            new java.math.BigDecimal(restaurant.get("ownerId").toString())
                                    .longValueExact(),
                            caller());
        } catch (RuntimeException unavailable) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "Restaurant ownership is unavailable");
        }
    }

    public boolean owner(Long id) {
        return admin()
                || orders.accessScope(id).map(o -> restaurant(o.getRestaurantId())).orElse(false);
    }

    public boolean customer(Long id) {
        return admin()
                || role("CUSTOMER")
                        && orders.accessScope(id).map(o -> self(o.getCustomerId())).orElse(false);
    }

    public boolean driver(Long id) {
        return (role("DRIVER") || admin())
                && orders.accessScope(id)
                        .map(
                                o ->
                                        Objects.equals(o.getDriverId(), caller())
                                                && o.getDriverId() != null)
                        .orElse(false);
    }

    public boolean read(Long id) {
        return admin()
                || orders.accessScope(id)
                        .map(
                                o ->
                                        self(o.getCustomerId())
                                                || self(o.getDriverId())
                                                || restaurant(o.getRestaurantId()))
                        .orElse(false);
    }
}
