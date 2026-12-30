package com.eatzy.auth.config;

import com.eatzy.auth.repository.DriverProfileRepository;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.auth.util.SecurityUtil;
import com.eatzy.common.security.AdminArea;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component("authAccess")
public class AuthAccess {
    private final DriverProfileRepository drivers;
    private final UserRepository users;

    public AuthAccess(DriverProfileRepository drivers, UserRepository users) {
        this.drivers = drivers;
        this.users = users;
    }

    public boolean area(AdminArea area) { return authority(area.authority()); }

    /**
     * Whether the caller is an administrator who looks after this account. The administrators themselves are changed
     * only through AdminService.
     */
    public boolean manages(Long userId) {
        return userId != null && users.findRoleNameById(userId).map(AuthAccess::areaOf).map(this::area).orElse(false);
    }

    /** The accounts that the caller looks after, by their role. */
    public Set<String> managedRoles() {
        var roles = new HashSet<String>();
        for (String role : List.of("RESTAURANT", "DRIVER", "CUSTOMER")) if (area(areaOf(role))) roles.add(role);
        if (area(AdminArea.ADMINS)) roles.add("ADMIN");
        return roles;
    }

    private static AdminArea areaOf(String roleName) {
        var authorities = SecurityUtil.authorities(roleName, true);
        return authorities.isEmpty() ? AdminArea.ADMINS : switch (authorities.get(0)) {
            case "ROLE_RESTAURANT" -> AdminArea.STORES;
            case "ROLE_DRIVER" -> AdminArea.DRIVERS;
            case "ROLE_CUSTOMER" -> AdminArea.CUSTOMERS;
            default -> null;
        };
    }

    public boolean authority(String authority) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated()
                && auth.getAuthorities().stream().anyMatch(a -> authority.equals(a.getAuthority()));
    }

    public boolean self(Long id) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Jwt jwt) || id == null) return false;
        Object user = jwt.getClaim("user");
        return user instanceof java.util.Map<?, ?> map && id.toString().equals(String.valueOf(map.get("id")));
    }

    public boolean selfEmail(String email) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return email != null && auth != null && auth.isAuthenticated() && email.equals(auth.getName());
    }

    public boolean driverProfile(Long id) {
        return area(AdminArea.DRIVERS) || (id != null && drivers.findOwnerIdById(id).map(this::self).orElse(false));
    }
}
