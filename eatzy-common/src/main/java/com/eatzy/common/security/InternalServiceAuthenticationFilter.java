package com.eatzy.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

/** Authenticates server credentials. Register in the security chain, never as a servlet filter bean. */
public final class InternalServiceAuthenticationFilter extends OncePerRequestFilter {
    public static final String SERVICE_HEADER = "X-Eatzy-Service";
    public static final String TOKEN_HEADER = "X-Eatzy-Service-Token";
    private static final Map<String, String> SERVICES = Map.of(
            "eatzy-order-service", "ORDER", "eatzy-payment-service", "PAYMENT",
            "eatzy-auth-service", "AUTH", "eatzy-restaurant-service", "RESTAURANT",
            "eatzy-communication-service", "COMMUNICATION", "eatzy-cart-service", "CART",
            "eatzy-interaction-service", "INTERACTION");
    private final Environment environment;

    public InternalServiceAuthenticationFilter(Environment environment) { this.environment = environment; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String service = request.getHeader(SERVICE_HEADER);
        String token = request.getHeader(TOKEN_HEADER);
        if (service == null && token == null) {
            chain.doFilter(request, response);
            return;
        }
        String role = SERVICES.get(service == null ? "" : service);
        String expected = role == null ? "" : environment.getProperty("eatzy.internal.credentials." + service,
                environment.getProperty("EATZY_" + role + "_SERVICE_TOKEN", ""));
        if (token == null || expected.length() < 32 || token.length() > 512
                || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Invalid service credentials");
            return;
        }
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(service, null,
                List.of(new SimpleGrantedAuthority("ROLE_INTERNAL_" + role))));
        SecurityContextHolder.setContext(context);
        chain.doFilter(request, response);
    }
}
