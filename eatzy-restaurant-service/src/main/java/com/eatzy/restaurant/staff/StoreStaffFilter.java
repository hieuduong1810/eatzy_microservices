package com.eatzy.restaurant.staff;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.StoreRight;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.restaurant.repository.RestaurantStaffRepository;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Gives a member of staff what their role allows at their store, for this request. It is read again each time, so a
 * new role or a lock counts at once. Register in the security chain, never as a servlet filter bean.
 */
public final class StoreStaffFilter extends OncePerRequestFilter {
    private final RestaurantStaffRepository staff;

    public StoreStaffFilter(RestaurantStaffRepository staff) {
        this.staff = staff;
    }

    public static String authority(Long restaurantId, StoreRight right) {
        return "STORE_" + restaurantId + "_" + right;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken token
                && token.getAuthorities().stream()
                        .anyMatch(authority -> "ROLE_RESTAURANT".equals(authority.getAuthority()))) {
            var member = staff.findByUserIdAndActiveTrue(userId());
            if (member.isPresent()) {
                List<GrantedAuthority> authorities = new ArrayList<>(token.getAuthorities());
                for (StoreRight right : member.get().getRole().rights())
                    authorities.add(
                            new SimpleGrantedAuthority(authority(member.get().getRestaurantId(), right)));
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(
                        new JwtAuthenticationToken(token.getToken(), authorities, token.getName()));
                SecurityContextHolder.setContext(context);
            }
        }
        chain.doFilter(request, response);
    }

    private static Long userId() {
        try {
            return SecurityUtils.getCurrentUserId();
        } catch (IdInvalidException nobody) {
            return null;
        }
    }
}
