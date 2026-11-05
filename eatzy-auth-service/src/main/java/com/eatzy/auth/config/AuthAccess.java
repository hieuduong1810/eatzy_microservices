package com.eatzy.auth.config;

import com.eatzy.auth.repository.DriverProfileRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component("authAccess")
public class AuthAccess {
    private final DriverProfileRepository drivers;

    public AuthAccess(DriverProfileRepository drivers) { this.drivers = drivers; }

    public boolean admin() { return authority("ROLE_ADMIN"); }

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
        return admin() || (id != null && drivers.findOwnerIdById(id).map(this::self).orElse(false));
    }
}
