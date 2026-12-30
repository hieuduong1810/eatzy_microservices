package com.eatzy.auth.web;

import com.eatzy.common.web.BoundedJsonBodyFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import java.util.Set;

/** Bounds public JSON commands before MVC deserialization/password hashing; uploads are separate. */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class AnonymousAuthBodyLimitFilter extends BoundedJsonBodyFilter {
    static final int MAX_BYTES = 64 * 1024;
    private static final Set<String> PATHS = Set.of(
            "/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/register/driver", "/api/v1/auth/register/restaurant",
            "/api/v1/auth/password/forgot", "/api/v1/auth/password/check",
            "/api/v1/auth/password/reset", "/api/v1/auth/password/change",
            "/api/v1/email/verify-otp", "/api/v1/email/resend");

    public AnonymousAuthBodyLimitFilter() {
        super(MAX_BYTES, "Authentication payload exceeds 64 KiB");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod())
                || !PATHS.contains(request.getRequestURI().substring(request.getContextPath().length()));
    }
}
