package com.eatzy.eatzyapigateway.config;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.reactive.config.EnableWebFlux;
import reactor.core.publisher.Mono;

@SpringJUnitConfig({SecurityConfig.class, DependencyErrorHandler.class, GatewayDependencyWireTest.Config.class})
class GatewayDependencyWireTest {
    @Autowired ApplicationContext context;
    @Autowired Endpoint endpoint;
    @Test void postConnectionFailureReturnsEnvelopeAndCorsWithoutReplayingCommand() {
        endpoint.calls = 0;
        WebTestClient.bindToApplicationContext(context).configureClient().baseUrl("http://localhost:8080").build().post().uri("/downstream")
                .header("Origin", "http://localhost:3000").exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "http://localhost:3000")
                .expectBody().jsonPath("$.statusCode").isEqualTo(503)
                .jsonPath("$.error").isEqualTo("Service Unavailable")
                .jsonPath("$.message").isEqualTo("Downstream service is unavailable");
        assertThat(endpoint.calls).isOne();
    }
    @Configuration @EnableWebFlux static class Config {
        @Bean Endpoint endpoint() { return new Endpoint(); }
    }
    @RestController static class Endpoint {
        int calls;
        @PostMapping("/downstream") Mono<String> unavailable() {
            calls++;
            return Mono.error(new java.net.ConnectException("private-host synthetic-credential"));
        }
    }
}
