package com.eatzy.restaurant.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.staff.StoreStaffFilter;
import com.eatzy.common.security.AdminArea;
import com.eatzy.common.security.StoreRight;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.Objects;

public final class CatalogAccess {
    private CatalogAccess() {}

    static boolean hasRole(String role) {
        return hasAuthority("ROLE_" + role);
    }

    private static boolean hasAuthority(String name) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated() && authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals(name));
    }

    /** An administrator who looks after the stores. */
    static boolean isAdmin() {
        return hasRole("ADMIN") && hasAuthority(AdminArea.STORES.authority());
    }

    static Long actorId() {
        try { return SecurityUtils.getCurrentUserId(); }
        catch (IdInvalidException exception) { throw new AccessDeniedException("Authenticated user required"); }
    }

    static void admin() {
        if (!isAdmin()) throw new AccessDeniedException("Administrator permission required");
    }

    private static boolean isOwner(Restaurant restaurant) {
        return hasRole("RESTAURANT") && restaurant != null && Objects.equals(restaurant.getOwnerId(), actorId());
    }

    /** Not for the staff, whatever their role. */
    static void owner(Restaurant restaurant) {
        if (!isAdmin() && !isOwner(restaurant))
            throw new AccessDeniedException("Only the owner of this store can do this");
    }

    /** Whether the caller is the owner, somebody who may do this at the store, or an administrator. */
    public static boolean may(Restaurant restaurant, StoreRight right) {
        return isAdmin() || isOwner(restaurant)
                || hasRole("RESTAURANT") && restaurant != null
                        && hasAuthority(StoreStaffFilter.authority(restaurant.getId(), right));
    }

    public static void require(Restaurant restaurant, StoreRight right) {
        if (!may(restaurant, right)) throw new AccessDeniedException("You cannot do this at this store");
    }

    static void createId(Long id) {
        if (id != null) throw new IllegalArgumentException("Create requests must not contain an existing id");
    }
}
