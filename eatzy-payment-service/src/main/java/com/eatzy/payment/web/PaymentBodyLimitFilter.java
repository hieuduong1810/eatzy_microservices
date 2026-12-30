package com.eatzy.payment.web;

import com.eatzy.common.web.BoundedJsonBodyFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Bound quote/admin/participant JSON before binding arrays, strings or unknown fields. */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class PaymentBodyLimitFilter extends BoundedJsonBodyFilter {
    public PaymentBodyLimitFilter() { super(64 * 1024, "Payment payload exceeds 64 KiB"); }
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !Set.of("POST", "PUT", "PATCH").contains(request.getMethod())
                || !(path.equals("/api/v1/vouchers") || path.startsWith("/api/v1/vouchers/")
                || path.equals("/api/v1/payment/calculate-discount")
                || path.startsWith("/api/v1/payment/sepay/")
                || path.startsWith("/api/v1/internal/payment/") || path.startsWith("/api/v1/payment/internal/"));
    }
}
