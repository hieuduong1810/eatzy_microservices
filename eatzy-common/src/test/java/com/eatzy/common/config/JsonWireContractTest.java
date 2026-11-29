package com.eatzy.common.config;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.time.Instant;
import java.util.*;

/** Real HTTP/converters/advice smoke, not a standalone mapper test. */
@SpringBootTest(
        classes = JsonWireContractTest.Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.application.name=wire-contract",
            "eureka.client.enabled=false",
            "spring.cloud.config.enabled=false",
            "spring.config.import=",
            "spring.http.converters.preferred-json-mapper=jackson2",
            "management.tracing.enabled=false",
            "spring.security.user.password=synthetic-test-only"
        })
class JsonWireContractTest {
    @Value("${local.server.port}")
    int port;

    final HttpClient http = HttpClient.newHttpClient();
    final ObjectMapper json = new ObjectMapper();

    HttpResponse<String> get(String path) throws Exception {
        return http.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void successfulJsonRetainsEnvelopeMoneyAndIsoTimestamp() throws Exception {
        var response = get("/wire/order");
        var node = json.readTree(response.body());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(node.path("statusCode").asInt()).isEqualTo(200);
        assertThat(node.path("data").path("amount").decimalValue()).isEqualByComparingTo("1.20");
        assertThat(node.path("data").path("createdAt").asText()).isEqualTo("2026-10-29T00:00:00Z");
        assertThat(node.path("data").path("workflowStatus").asText()).isEqualTo("ACTIVE");
    }

    @Test
    void paginationRetainsMetaAndResultAndJwksRemainsUnwrapped() throws Exception {
        var page = json.readTree(get("/wire/page").body());
        assertThat(page.path("data").path("meta").path("page").asInt()).isOne();
        assertThat(page.path("data").path("result").size()).isOne();
        var keys = json.readTree(get("/.well-known/jwks.json").body());
        assertThat(keys.has("statusCode")).isFalse();
        assertThat(keys.path("keys").size()).isOne();
    }

    @Test
    void errorStatusAndEnvelopeArePreserved() throws Exception {
        var response = get("/wire/conflict");
        var node = json.readTree(response.body());
        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(node.path("statusCode").asInt()).isEqualTo(409);
        assertThat(node.path("message").asText()).isEqualTo("Synthetic conflict");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {204, 205, 304})
    void contentForbiddenStatusesNeverReceiveAnEnvelope(int status) throws Exception {
        var response = get("/wire/no-content/" + status);
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.body()).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(
            strings = {"deadlock", "pessimistic", "optimistic", "unique"})
    void databaseContentionReturnsSanitized409(String kind) throws Exception {
        var response = get("/wire/database-conflict/" + kind);
        assertThat(response.statusCode()).isEqualTo(409);
        var node = json.readTree(response.body());
        assertThat(node.path("statusCode").asInt()).isEqualTo(409);
        assertThat(node.path("error").asText()).isEqualTo("Conflict");
        assertThat(response.body())
                .doesNotContain("private-table", "SQL", "internal-credential", "1213");
    }

    HttpResponse<String> post(String path, String contentType, String body) throws Exception {
        return http.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Content-Type", contentType)
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void wrongHttpMethodRetains405AndAllowHeader() throws Exception {
        var response = post("/wire/order", "application/json", "{}");
        assertThat(response.statusCode()).isEqualTo(405);
        assertThat(response.headers().firstValue("Allow").orElse("")).contains("GET");
        assertThat(json.readTree(response.body()).path("statusCode").asInt()).isEqualTo(405);
    }

    @Test
    void unsupportedContentTypeRetains415AndSupportedTypes() throws Exception {
        var response = post("/wire/input", "text/plain", "not-json");
        assertThat(response.statusCode()).isEqualTo(415);
        assertThat(response.headers().firstValue("Accept").orElse("")).contains("application/json");
        assertThat(json.readTree(response.body()).path("statusCode").asInt()).isEqualTo(415);
    }

    @Test
    void unacceptableResponseTypeReturns406WithoutForcingJson() throws Exception {
        var response =
                http.send(
                        HttpRequest.newBuilder(
                                        URI.create("http://127.0.0.1:" + port + "/wire/order"))
                                .header("Accept", "application/x-unavailable-fixture")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(406);
        assertThat(response.body()).isEmpty();
    }

    @Test
    void classLevelValidationProduces400InsteadOfFailingInsideTheErrorHandler() throws Exception {
        var valid = post("/wire/input", "application/json", "{\"start\":1,\"end\":5}");
        assertThat(valid.statusCode()).isEqualTo(200);
        var invalid = post("/wire/input", "application/json", "{\"start\":5,\"end\":1}");
        assertThat(invalid.statusCode()).isEqualTo(400);
        assertThat(json.readTree(invalid.body()).path("message").asText())
                .isEqualTo("Start must not exceed end");
    }

    @Test
    void malformedAndMissingBodyStaySanitized400() throws Exception {
        for (String body : List.of("{\"start\":", "")) {
            var response = post("/wire/input", "application/json", body);
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(json.readTree(response.body()).path("statusCode").asInt()).isEqualTo(400);
            assertThat(response.body())
                    .doesNotContain("JsonParseException", "com.fasterxml", "stackTrace");
        }
    }

    @Test
    void multipleFieldErrorsKeepTheExistingMessageArray() throws Exception {
        var response = post("/wire/input", "application/json", "{}");
        assertThat(response.statusCode()).isEqualTo(400);
        var errors = json.readTree(response.body()).path("message");
        assertThat(errors.isArray()).isTrue();
        assertThat(errors.size()).isEqualTo(2);
    }

    @Test
    void responseStatusExceptionRetainsRetryHeaders() throws Exception {
        var response = get("/wire/rate");
        assertThat(response.statusCode()).isEqualTo(429);
        assertThat(response.headers().firstValue("Retry-After")).contains("7");
        assertThat(json.readTree(response.body()).path("statusCode").asInt()).isEqualTo(429);
    }

    @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE)
    @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
    @jakarta.validation.Constraint(validatedBy = RangeValidator.class)
    public @interface ValidRange {
        String message() default "Start must not exceed end";

        Class<?>[] groups() default {};

        Class<? extends jakarta.validation.Payload>[] payload() default {};
    }

    @ValidRange
    record Range(
            @jakarta.validation.constraints.NotNull Integer start,
            @jakarta.validation.constraints.NotNull Integer end) {}

    public static class RangeValidator
            implements jakarta.validation.ConstraintValidator<ValidRange, Range> {
        public boolean isValid(Range range, jakarta.validation.ConstraintValidatorContext context) {
            return range == null
                    || range.start() == null
                    || range.end() == null
                    || range.start() <= range.end();
        }
    }

    record Order(BigDecimal amount, Instant createdAt, String workflowStatus) {}

    @Configuration
    @EnableAutoConfiguration
    @Import({
        Endpoint.class,
        FormatRestResponse.class,
        com.eatzy.common.exception.GlobalException.class
    })
    static class Application {
        @Bean
        SecurityFilterChain security(HttpSecurity http) throws Exception {
            return http.csrf(c -> c.disable())
                    .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                    .build();
        }
    }

    @RestController
    static class Endpoint {
        @GetMapping("/wire/no-content/{status}")
        org.springframework.http.ResponseEntity<Map<String, Object>> noContent(@PathVariable int status) {
            return org.springframework.http.ResponseEntity.status(status).body(Map.of("mustNotAppear", true));
        }
        @GetMapping("/wire/database-conflict/{kind}")
        Object databaseConflict(@PathVariable String kind) {
            String detail = "SQL private-table internal-credential 1213";
            throw switch (kind) {
                case "deadlock" -> new org.springframework.dao.CannotAcquireLockException(detail);
                case "pessimistic" -> new org.springframework.dao
                        .PessimisticLockingFailureException(detail);
                case "optimistic" -> new org.springframework.dao.OptimisticLockingFailureException(
                        detail);
                default -> new org.springframework.dao.DataIntegrityViolationException(detail);
            };
        }

        @GetMapping("/wire/rate")
        Object rate() {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.TOO_MANY_REQUESTS, "Synthetic limit") {
                @Override
                public org.springframework.http.HttpHeaders getHeaders() {
                    var headers = new org.springframework.http.HttpHeaders();
                    headers.set("Retry-After", "7");
                    return headers;
                }
            };
        }

        @PostMapping(value = "/wire/input", consumes = "application/json")
        Range input(@jakarta.validation.Valid @RequestBody Range input) {
            return input;
        }

        @GetMapping("/wire/order")
        Order order() {
            return new Order(
                    new BigDecimal("1.20"), Instant.parse("2026-10-29T00:00:00Z"), "ACTIVE");
        }

        @GetMapping("/.well-known/jwks.json")
        Map<String, Object> keys() {
            return Map.of("keys", List.of(Map.of("kty", "RSA")));
        }

        @GetMapping("/wire/page")
        ResultPaginationDTO page() {
            var page = new ResultPaginationDTO();
            var meta = new ResultPaginationDTO.Meta();
            meta.setPage(1);
            meta.setPageSize(20);
            meta.setTotal(1);
            meta.setPages(1);
            page.setMeta(meta);
            page.setResult(List.of(Map.of("id", 1)));
            return page;
        }

        @GetMapping("/wire/conflict")
        Object conflict() {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "Synthetic conflict");
        }
    }
}
