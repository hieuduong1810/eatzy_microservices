package com.eatzy.cart.web;

import com.eatzy.common.web.BoundedJsonBodyFilter;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Set;

/** Bound cart replacement JSON before Jackson allocates its graph. */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class CartBodyLimitFilter extends BoundedJsonBodyFilter {
    static final int MAX_BYTES = 256 * 1024;

    public CartBodyLimitFilter() {
        super(MAX_BYTES, "Cart payload exceeds 256 KiB");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !Set.of("POST", "PUT", "PATCH").contains(request.getMethod())
                || !(path.equals("/api/v1/carts") || path.startsWith("/api/v1/carts/"));
    }
}
