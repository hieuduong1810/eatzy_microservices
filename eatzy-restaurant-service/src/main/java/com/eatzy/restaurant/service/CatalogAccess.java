package com.eatzy.restaurant.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.restaurant.domain.Restaurant;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.Objects;

final class CatalogAccess {
    private CatalogAccess() {}

    static boolean hasRole(String role) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated() && authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_" + role));
    }

    static Long actorId() {
        try { return SecurityUtils.getCurrentUserId(); }
        catch (IdInvalidException exception) { throw new AccessDeniedException("Authenticated user required"); }
    }

    static void admin() {
        if (!hasRole("ADMIN")) throw new AccessDeniedException("Administrator permission required");
    }

    static void owner(Restaurant restaurant) {
        if (hasRole("ADMIN")) return;
        if (!hasRole("RESTAURANT") || restaurant == null || !Objects.equals(restaurant.getOwnerId(), actorId()))
            throw new AccessDeniedException("You may only change your own restaurant catalog");
    }

    static void createId(Long id) {
        if (id != null) throw new IllegalArgumentException("Create requests must not contain an existing id");
    }
}
