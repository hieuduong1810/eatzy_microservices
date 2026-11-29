package com.eatzy.eatzyapigateway.config;

import static org.assertj.core.api.Assertions.*;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

class DependencyErrorHandlerTest {
    DependencyErrorHandler handler = new DependencyErrorHandler();
    MockServerWebExchange exchange() {
        return MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/orders"));
    }
    @Test void failedConnectionAndDnsReturnSanitized503WithoutRetry() {
        for (var error : java.util.List.of(new ConnectException("private-host:8084 credential"),
                new UnknownHostException("private-host"))) {
            var exchange = exchange();
            handler.handle(exchange, new IllegalStateException("wrapper", error)).block();
            assertThat(exchange.getResponse().getStatusCode().value()).isEqualTo(503);
            assertThat(exchange.getResponse().getBodyAsString().block())
                    .contains("\"statusCode\":503", "\"data\":null").doesNotContain("private-host", "credential");
            assertThat(exchange.getResponse().getHeaders().getFirst("Retry-After")).isNull();
        }
    }
    @Test void deadlineReturns504AndWarnsThatTheCommandMayHaveCommitted() {
        var exchange = exchange();
        handler.handle(exchange, new TimeoutException("private-host")).block();
        assertThat(exchange.getResponse().getStatusCode().value()).isEqualTo(504);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("operation status may be unknown")
                .doesNotContain("private-host");
    }
    @Test void unexpectedErrorsAreLeftToTheNormalErrorHandler() {
        var error = new IllegalArgumentException("unexpected application bug");
        assertThatThrownBy(() -> handler.handle(exchange(), error).block()).isSameAs(error);
    }
    @Test void alreadyCommittedResponseIsNeverRewritten() {
        var exchange = exchange();
        exchange.getResponse().setComplete().block();
        var error = new IllegalStateException(new ConnectException("private-host"));
        assertThatThrownBy(() -> handler.handle(exchange, error).block()).isSameAs(error);
        assertThat(exchange.getResponse().getBodyAsString().block()).isEmpty();
    }
}
