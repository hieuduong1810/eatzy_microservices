package com.eatzy.common.exception;

import com.eatzy.common.dto.RestResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import java.net.SocketTimeoutException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Preserve bounded business errors; never turn a service-credential failure into user logout. */
@RestControllerAdvice
@ConditionalOnClass(name = "feign.FeignException")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FeignFailureAdvice {
    private final ObjectMapper json = new ObjectMapper();

    @ExceptionHandler(FeignException.class)
    public ResponseEntity<RestResponse<Object>> handle(FeignException failure) {
        int status = failure.status();
        boolean internal = failure.request() != null && failure.request().url().contains("/internal/");
        boolean timeout = false;
        Throwable cause = failure;
        for (int depth = 0; cause != null && depth < 32; depth++, cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException) { timeout = true; break; }
            if (cause.getCause() == cause) break;
        }
        String message;
        if (timeout) { status = 504; message = "A dependent service timed out"; }
        else if (status < 400 || status >= 500 || (internal && (status == 401 || status == 403))) {
            status = 503; message = "A dependent service is temporarily unavailable";
        } else {
            message = switch (status) {
                case 400, 422 -> "Request validation failed in a dependent service";
                case 401 -> "Authentication required";
                case 403 -> "Access Denied";
                case 404 -> "Resource not found";
                case 409 -> "Data changed concurrently; refresh and try again";
                case 429 -> "Too many requests; try again later";
                default -> "Request rejected by a dependent service";
            };
            // Only the existing public business-message envelope is eligible for forwarding.
            if (status == 400 || status == 409 || status == 422) {
                byte[] content = failure.content();
                if (content != null && content.length <= 8192) try {
                    var body = json.readTree(content);
                    var text = body.path("message");
                    if (body.path("statusCode").asInt() == status && text.isTextual()
                            && !text.asText().isBlank() && text.asText().length() <= 512
                            && text.asText().chars().noneMatch(Character::isISOControl)) message = text.asText();
                } catch (Exception ignored) { /* Do not forward HTML, stack traces or arbitrary upstream bodies. */ }
            }
        }
        var body = new RestResponse<Object>();
        body.setStatusCode(status);
        body.setError(status < 500 ? "Request rejected" : "Dependency error");
        body.setMessage(message);
        var response = ResponseEntity.status(status);
        if (status == 429 || status == 503) response.header("Retry-After", "5");
        return response.body(body);
    }
}
