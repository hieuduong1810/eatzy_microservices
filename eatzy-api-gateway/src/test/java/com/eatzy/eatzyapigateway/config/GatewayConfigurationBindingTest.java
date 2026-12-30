package com.eatzy.eatzyapigateway.config;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.*;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.core.env.*;
import org.springframework.core.io.ClassPathResource;

class GatewayConfigurationBindingTest {
    @Test
    void shippedYamlBindsRealGatewayFivePropertiesAndKeepsExplicitRoutes() throws Exception {
        var environment = new StandardEnvironment();
        for (var source :
                new YamlPropertySourceLoader()
                        .load("gateway", new ClassPathResource("application.yml")))
            environment.getPropertySources().addFirst(source);
        var prefix =
                org.springframework.core.annotation.AnnotatedElementUtils.findMergedAnnotation(
                                GatewayProperties.class, ConfigurationProperties.class)
                        .prefix();
        var properties =
                Binder.get(environment)
                        .bind(prefix, Bindable.of(GatewayProperties.class))
                        .orElseThrow(
                                () -> new IllegalStateException("Gateway routes did not bind"));
        assertThat(properties.getRoutes())
                .extracting(RouteDefinition::getId)
                .contains(
                        "eatzy-auth-service",
                        "eatzy-restaurant-service",
                        "eatzy-order-service",
                        "eatzy-payment-service",
                        "eatzy-interaction-service",
                        "eatzy-communication-service-ws",
                        "eatzy-ai-service");
        assertThat(environment.getProperty(prefix + ".discovery.locator.enabled", Boolean.class))
                .isFalse();
        var auth = properties.getRoutes().stream().filter(r -> r.getId().equals("eatzy-auth-service")).findFirst().orElseThrow();
        var path = auth.getPredicates().stream().filter(p -> p.getName().equals("Path")).findFirst().orElseThrow();
        var config = new org.springframework.cloud.gateway.handler.predicate.PathRoutePredicateFactory.Config();
        config.setPatterns(new java.util.ArrayList<>(path.getArgs().values()));
        var predicate = new org.springframework.cloud.gateway.handler.predicate.PathRoutePredicateFactory(new org.springframework.boot.webflux.autoconfigure.WebFluxProperties()).apply(config);
        for (String route : java.util.List.of("/api/v1/driver-kyc-revisions/pending", "/api/v1/driver-profiles/1/kyc-revisions", "/api/v1/driver-profiles/1/kyc-revisions/2/review", "/api/v1/files", "/api/v1/files/12345678-1234-1234-1234-1234567890ab", "/api/v1/auth/password/forgot", "/api/v1/auth/register/driver", "/api/v1/auth/register/restaurant"))
            assertThat(predicate.test(org.springframework.mock.web.server.MockServerWebExchange.from(org.springframework.mock.http.server.reactive.MockServerHttpRequest.get(route)))).as(route).isTrue();
        assertThat(predicate.test(org.springframework.mock.web.server.MockServerWebExchange.from(org.springframework.mock.http.server.reactive.MockServerHttpRequest.get("/api/v1/driver-kyc-revisions-forged")))).isFalse();
        assertThat(properties.getDefaultFilters()).isNotEmpty();
    }
}
