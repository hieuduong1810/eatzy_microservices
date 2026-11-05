package com.eatzy.auth.config;

import com.eatzy.common.dto.RestResponse;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.*;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/** Security filters run outside MVC advice; keep their error envelopes sanitized as well. */
@Component
public class CustomAuthenticationEntryPoint
        implements AuthenticationEntryPoint, AccessDeniedHandler {
    private final ObjectMapper objectMapper;

    public CustomAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException failure)
            throws IOException {
        if (failure instanceof AuthenticationServiceException) {
            response.setHeader("Retry-After", "5");
            write(
                    response,
                    503,
                    "Service unavailable",
                    "Account verification is temporarily unavailable");
        } else {
            response.setHeader("WWW-Authenticate", "Bearer");
            write(response, 401, "Unauthorized", "Access token is missing, invalid or expired");
        }
    }

    @Override
    public void handle(
            HttpServletRequest request, HttpServletResponse response, AccessDeniedException failure)
            throws IOException {
        write(response, 403, "Forbidden", "You do not have permission to access this resource");
    }

    private void write(HttpServletResponse response, int status, String error, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        var body = new RestResponse<Object>();
        body.setStatusCode(status);
        body.setError(error);
        body.setMessage(message);
        objectMapper.writeValue(response.getWriter(), body);
    }
}
