package com.eatzy.order.config;

import com.eatzy.common.security.AdminArea;
import com.eatzy.common.security.StoreRight;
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

    /** An administrator who looks after one of these. */
    private boolean area(AdminArea... areas) {
        for (AdminArea area : areas) if (authority(area.authority())) return true;
        return false;
    }

    public boolean role(String role) {
        return authority("ROLE_" + role);
    }

    private boolean authority(String name) {
        var a = SecurityContextHolder.getContext().getAuthentication();
        return a != null
                && a.isAuthenticated()
                && a.getAuthorities().stream().anyMatch(x -> x.getAuthority().equals(name));
    }

    private Long caller() {
        try {
            return SecurityUtils.getCurrentUserId();
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isCaller(Long id) {
        return id != null && Objects.equals(id, caller());
    }

    /** The orders of a customer: their own, or for an administrator of the customers. */
    public boolean asCustomer(Long id) {
        return isCaller(id) || area(AdminArea.CUSTOMERS);
    }

    /** The same for a driver. */
    public boolean asDriver(Long id) {
        return isCaller(id) || area(AdminArea.DRIVERS);
    }

    /** Whoever works at the store may see its orders. */
    public boolean restaurant(Long id) {
        return store(id, StoreRight.VIEW_ORDERS);
    }

    public boolean insights(Long restaurantId) {
        return store(restaurantId, StoreRight.VIEW_INSIGHTS);
    }

    private boolean store(Long id, StoreRight right) {
        if (area(AdminArea.STORES)) return true;
        if (!role("RESTAURANT") || id == null) return false;
        try {
            var restaurant = restaurants.getRestaurantById(id);
            if (restaurant == null) return false;
            if (restaurant.get("ownerId") != null
                    && isCaller(
                            new java.math.BigDecimal(restaurant.get("ownerId").toString())
                                    .longValueExact())) return true;
            // Not the owner, so perhaps one of the staff. Without a store the answer is 400
            var access = restaurants.getMyAccess();
            return access != null && access.may(id, right);
        } catch (feign.FeignException.BadRequest noStore) {
            return false;
        } catch (RuntimeException unavailable) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "Restaurant ownership is unavailable");
        }
    }

    /** Accept, decline, call a driver. */
    public boolean handles(Long id) {
        return order(id, StoreRight.HANDLE_ORDERS);
    }

    public boolean marksReady(Long id) {
        return order(id, StoreRight.MARK_READY);
    }

    private boolean order(Long id, StoreRight right) {
        return area(AdminArea.STORES)
                || orders.accessScope(id).map(o -> store(o.getRestaurantId(), right)).orElse(false);
    }

    public boolean customer(Long id) {
        return area(AdminArea.CUSTOMERS)
                || role("CUSTOMER")
                        && orders.accessScope(id).map(o -> isCaller(o.getCustomerId())).orElse(false);
    }

    public boolean driver(Long id) {
        return (role("DRIVER") || area(AdminArea.DRIVERS))
                && orders.accessScope(id)
                        .map(
                                o ->
                                        Objects.equals(o.getDriverId(), caller())
                                                && o.getDriverId() != null)
                        .orElse(false);
    }

    public boolean read(Long id) {
        return area(
                        AdminArea.OVERVIEW,
                        AdminArea.STORES,
                        AdminArea.DRIVERS,
                        AdminArea.CUSTOMERS,
                        AdminArea.FINANCE)
                || orders.accessScope(id)
                        .map(
                                o ->
                                        isCaller(o.getCustomerId())
                                                || isCaller(o.getDriverId())
                                                || restaurant(o.getRestaurantId()))
                        .orElse(false);
    }
}
