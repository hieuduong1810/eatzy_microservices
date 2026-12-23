package com.eatzy.auth.web;

import com.eatzy.common.web.BoundedJsonBodyFilter;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class AdministrationBodyLimitFilter extends BoundedJsonBodyFilter {
    static final int MAX_BYTES = 64 * 1024;

    public AdministrationBodyLimitFilter() {
        super(MAX_BYTES, "Administration payload exceeds 64 KiB");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !Set.of("POST", "PUT", "PATCH").contains(request.getMethod())
                || !(path.equals("/api/v1/roles") || path.equals("/api/v1/permissions"));
    }
}
