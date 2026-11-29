package com.eatzy.eatzyapigateway.config;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.reactive.config.EnableWebFlux;

@SpringJUnitConfig({SecurityConfig.class,GatewayBoundaryTest.Config.class})
@org.springframework.test.context.TestPropertySource(properties = "EATZY_METRICS_TOKEN=synthetic-gateway-metrics-credential-only")
class GatewayBoundaryTest {
    @Autowired ApplicationContext context;
    WebTestClient client;
    @BeforeEach void setup() {client=WebTestClient.bindToApplicationContext(context).configureClient().baseUrl("http://localhost").build();}
    @Test void internalApisCannotBeReachedThroughGateway() {
        for(String path:java.util.List.of("/api/v1/internal/payment/test","/api/v1/users/internal/1","/service/api/v1/internal/test"))
            client.get().uri(path).exchange().expectStatus().isForbidden();
    }
    @Test void normalApplicationRouteRemainsAvailable() {
        client.get().uri("/api/v1/orders").exchange().expectStatus().isOk();
    }
    @Test void metricsCredentialIsExactPathAndCannotBypassInternalBoundary() {
        String token = "synthetic-gateway-metrics-credential-only";
        String header = com.eatzy.common.security.MetricsCredentials.HEADER;
        client.get().uri("/actuator/prometheus").exchange().expectStatus().isForbidden();
        client.get().uri("/actuator/prometheus").header(header, token).exchange().expectStatus().isOk();
        client.get().uri("/actuator/prometheus").header(header, token, token).exchange().expectStatus().isForbidden();
        client.post().uri("/actuator/prometheus").header(header, token).exchange().expectStatus().isForbidden();
        client.get().uri("/api/v1/internal/payment/test").header(header, token).exchange().expectStatus().isForbidden();
    }
    @Test void unknownOriginCannotMakeCredentialedRequests() {
        var source=context.getBean(org.springframework.web.cors.reactive.CorsConfigurationSource.class);
        var exchange=org.springframework.mock.web.server.MockServerWebExchange.from(
                org.springframework.mock.http.server.reactive.MockServerHttpRequest.get("http://localhost/api/v1/orders").header("Origin","http://localhost:3000"));
        org.assertj.core.api.Assertions.assertThat(source.getCorsConfiguration(exchange).getAllowedOrigins()).contains("http://localhost:3000");
        client.options().uri("/api/v1/orders").header("Origin","https://untrusted.example.test")
                .header("Access-Control-Request-Method","GET").exchange().expectStatus().isForbidden();
        client.options().uri("/api/v1/orders").header("Origin","http://localhost:3000")
                .header("Access-Control-Request-Method","GET").exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin","http://localhost:3000");
    }
    @Configuration @EnableWebFlux static class Config {
        @Bean TestEndpoint endpoint() {return new TestEndpoint();}
    }
    @RestController static class TestEndpoint {
        @GetMapping("/**") String ok() {return "ok";}
    }
}
