package com.eatzy.eatzyapigateway.config;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeoutException;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

/** Translate transport failures only. Never retry a potentially committed command. */
@Component
@Order(-2)
public class DependencyErrorHandler implements WebExceptionHandler {
    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable error) {
        HttpStatus status = status(error);
        if (status == null || exchange.getResponse().isCommitted()) return Mono.error(error);
        String message = status == HttpStatus.GATEWAY_TIMEOUT
                ? "Downstream service timed out; operation status may be unknown"
                : "Downstream service is unavailable";
        byte[] body = ("{\"statusCode\":" + status.value() + ",\"error\":\"" + status.getReasonPhrase()
                + "\",\"message\":\"" + message + "\",\"data\":null}").getBytes(StandardCharsets.UTF_8);
        var response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }

    private HttpStatus status(Throwable error) {
        Throwable cause = error;
        for (int depth = 0; cause != null && depth < 32; depth++, cause = cause.getCause()) {
            if (cause instanceof ConnectException || cause instanceof UnknownHostException)
                return HttpStatus.SERVICE_UNAVAILABLE;
            if (cause instanceof SocketTimeoutException || cause instanceof TimeoutException
                    || cause instanceof io.netty.handler.timeout.TimeoutException)
                return HttpStatus.GATEWAY_TIMEOUT;
            if (cause instanceof org.springframework.cloud.gateway.support.NotFoundException missing
                    && missing.getStatusCode().value() == 503) return HttpStatus.SERVICE_UNAVAILABLE;
        }
        return null;
    }
}
