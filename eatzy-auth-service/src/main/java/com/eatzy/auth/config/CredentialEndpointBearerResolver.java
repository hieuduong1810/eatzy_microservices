package com.eatzy.auth.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.server.resource.web.*;

/** Password, verification and refresh-cookie endpoints authenticate their own credentials. */
public final class CredentialEndpointBearerResolver implements BearerTokenResolver {
    private final DefaultBearerTokenResolver access=new DefaultBearerTokenResolver();
    @Override public String resolve(HttpServletRequest request){
        String path=request.getRequestURI().substring(request.getContextPath().length());
        boolean ownCredentials=("GET".equals(request.getMethod()) && path.equals("/api/v1/auth/refresh"))
            || ("POST".equals(request.getMethod()) && (path.equals("/api/v1/auth/login") || path.equals("/api/v1/auth/register")))
            || path.startsWith("/api/v1/email/");
        return ownCredentials?null:access.resolve(request);
    }
}
