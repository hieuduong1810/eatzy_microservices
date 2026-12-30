package com.eatzy.auth.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.server.resource.web.*;

/** Password, verification and refresh-cookie endpoints authenticate their own credentials. */
public final class CredentialEndpointBearerResolver implements BearerTokenResolver {
    private static final java.util.Set<String> OWN_CREDENTIALS = java.util.Set.of(
        "/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/register/driver", "/api/v1/auth/register/restaurant",
        "/api/v1/auth/password/forgot", "/api/v1/auth/password/check", "/api/v1/auth/password/reset");
    private final DefaultBearerTokenResolver access=new DefaultBearerTokenResolver();
    @Override public String resolve(HttpServletRequest request){
        String path=request.getRequestURI().substring(request.getContextPath().length());
        boolean ownCredentials=("GET".equals(request.getMethod()) && path.equals("/api/v1/auth/refresh"))
            || ("POST".equals(request.getMethod()) && OWN_CREDENTIALS.contains(path))
            || path.startsWith("/api/v1/email/");
        return ownCredentials?null:access.resolve(request);
    }
}
