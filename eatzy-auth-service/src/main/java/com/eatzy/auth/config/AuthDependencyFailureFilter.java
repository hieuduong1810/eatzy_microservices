package com.eatzy.auth.config;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Bearer failure handlers rethrow service failures; format them before they leave the filter chain.
 */
public final class AuthDependencyFailureFilter extends OncePerRequestFilter {
    private final CustomAuthenticationEntryPoint errors;

    public AuthDependencyFailureFilter(CustomAuthenticationEntryPoint errors) {
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } catch (AuthenticationServiceException unavailable) {
            if (response.isCommitted()) throw unavailable;
            errors.commence(request, response, unavailable);
        }
    }
}
