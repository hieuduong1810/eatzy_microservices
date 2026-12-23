package com.eatzy.common.config;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public class FeignClientInterceptor implements RequestInterceptor {

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private final org.springframework.core.env.Environment environment;

    public FeignClientInterceptor(org.springframework.core.env.Environment environment) {
        this.environment = environment;
    }

    @Override
    public void apply(RequestTemplate template) {
        // Only explicitly internal contracts may use server credentials. Never forward a browser-supplied service header.
        template.removeHeader("X-Eatzy-Service");
        template.removeHeader("X-Eatzy-Service-Token");
        if (template.path().contains("/internal/")) {
            String token = environment.getProperty("eatzy.internal.token", environment.getProperty("EATZY_INTERNAL_TOKEN", ""));
            if (token.length() < 32) throw new IllegalStateException("Internal service credentials are not configured");
            template.removeHeader(AUTHORIZATION_HEADER);
            template.header("X-Eatzy-Service", environment.getRequiredProperty("spring.application.name"));
            template.header("X-Eatzy-Service-Token", token);
            return;
        }
        ServletRequestAttributes requestAttributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (requestAttributes != null) {
            HttpServletRequest request = requestAttributes.getRequest();
            String authorizationHeader = request.getHeader(AUTHORIZATION_HEADER);
            if (authorizationHeader != null) {
                template.header(AUTHORIZATION_HEADER, authorizationHeader);
            }
        }
    }
}
