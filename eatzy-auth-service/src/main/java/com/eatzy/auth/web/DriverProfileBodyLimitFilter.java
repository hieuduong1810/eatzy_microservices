package com.eatzy.auth.web;

import com.eatzy.common.web.BoundedJsonBodyFilter;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.regex.Pattern;

/** Profile JSON carries URLs and fields; upload routes remain separate. */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class DriverProfileBodyLimitFilter extends BoundedJsonBodyFilter {
    static final int MAX_BYTES = 64 * 1024;
    private static final Pattern PATH =
            Pattern.compile("/api/v1/driver-profiles(?:/[0-9]+/kyc-revisions(?:/[0-9]+/review)?)?");

    public DriverProfileBodyLimitFilter() {
        super(MAX_BYTES, "Driver profile payload exceeds 64 KiB");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !Set.of("POST", "PUT", "PATCH").contains(request.getMethod())
                || !PATH.matcher(
                                request.getRequestURI()
                                        .substring(request.getContextPath().length()))
                        .matches();
    }
}
