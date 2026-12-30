package com.eatzy.interaction.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.Objects;

public final class InteractionAccess {
    private InteractionAccess() {}
    public static boolean authority(String name) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated() && auth.getAuthorities().stream()
                .anyMatch(a -> name.equals(a.getAuthority()));
    }
    public static Long actor() {
        try { return SecurityUtils.getCurrentUserId(); }
        catch (IdInvalidException e) { throw new AccessDeniedException("Authenticated customer required"); }
    }
    public static void owner(Long customerId) {
        if (!authority("AREA_CUSTOMERS") && !Objects.equals(actor(), customerId))
            throw new AccessDeniedException("This resource belongs to another customer");
    }
}
