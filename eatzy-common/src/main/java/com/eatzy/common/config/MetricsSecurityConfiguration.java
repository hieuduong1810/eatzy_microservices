package com.eatzy.common.config;

import com.eatzy.common.security.MetricsCredentials;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

/** Exact-path chain: scraping requires neither a privileged user login nor an Auth RPC. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class MetricsSecurityConfiguration {
    @Bean
    @Order(-100)
    public SecurityFilterChain eatzyMetricsSecurity(HttpSecurity http, Environment environment) throws Exception {
        http.securityMatcher("/actuator/prometheus")
                .csrf(csrf -> csrf.disable())
                .requestCache(cache -> cache.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(form -> form.disable()).httpBasic(basic -> basic.disable())
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, failure) ->
                        response.sendError(401, "Metrics credentials required")))
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole("METRICS"))
                .addFilterBefore(new MetricsFilter(environment), AnonymousAuthenticationFilter.class);
        return http.build();
    }

    // Deliberately not a servlet filter bean: it must never authenticate a business route.
    private static final class MetricsFilter extends OncePerRequestFilter {
        private final Environment environment;
        MetricsFilter(Environment environment) { this.environment = environment; }

        @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            if (!"GET".equals(request.getMethod()) || !MetricsCredentials.matches(environment,
                    Collections.list(request.getHeaders(MetricsCredentials.HEADER)))) {
                response.sendError(401, "Metrics credentials required");
                return;
            }
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new UsernamePasswordAuthenticationToken("eatzy-metrics", null,
                    List.of(new SimpleGrantedAuthority("ROLE_METRICS"))));
            SecurityContextHolder.setContext(context);
            chain.doFilter(request, response);
        }
    }
}
