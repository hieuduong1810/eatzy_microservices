package com.eatzy.eatzyapigateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.util.Arrays;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {
    @org.springframework.beans.factory.annotation.Value("${APP_ALLOWED_ORIGINS:http://localhost:3000,http://localhost:3001,http://localhost:3002,http://localhost:3003,http://localhost:3004}")
    private String allowedOrigins;

    @Bean
    public SecurityWebFilterChain springSecurityFilterChain(ServerHttpSecurity http, org.springframework.core.env.Environment environment) {
        http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(
                        new org.springframework.security.web.server.authentication.HttpStatusServerEntryPoint(org.springframework.http.HttpStatus.FORBIDDEN)))
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers("/actuator/prometheus").access((authentication, context) -> reactor.core.publisher.Mono.just(
                                new org.springframework.security.authorization.AuthorizationDecision(
                                        org.springframework.http.HttpMethod.GET.equals(context.getExchange().getRequest().getMethod())
                                                && com.eatzy.common.security.MetricsCredentials.matches(environment,
                                                context.getExchange().getRequest().getHeaders().get(com.eatzy.common.security.MetricsCredentials.HEADER)))))
                        .anyExchange().access((authentication, context) -> reactor.core.publisher.Mono.just(
                                new org.springframework.security.authorization.AuthorizationDecision(
                                        context.getExchange().getRequest().getPath().elements().stream().noneMatch(
                                                element -> element instanceof org.springframework.http.server.PathContainer.PathSegment segment
                                                        && "internal".equals(segment.valueToMatch())))))
                );
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(Arrays.stream(allowedOrigins.split(",")).map(String::trim).filter(origin->!origin.isEmpty()).toList());
        config.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        config.setAllowedHeaders(Arrays.asList("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
