package com.eatzy.auth.controller;

import com.eatzy.auth.service.AuthAdmissionException;
import com.eatzy.common.dto.RestResponse;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(
        assignableTypes = {
            AuthController.class,
            EmailVerificationController.class,
            PasswordController.class,
            MediaFileController.class
        })
public class AuthAdmissionAdvice {
    @ExceptionHandler(AuthAdmissionException.class)
    public ResponseEntity<RestResponse<Object>> rejected(AuthAdmissionException ex) {
        RestResponse<Object> body = new RestResponse<>();
        body.setStatusCode(ex.status());
        body.setError(ex.status() == 429 ? "Too Many Requests" : "Service Unavailable");
        body.setMessage(ex.getMessage());
        return ResponseEntity.status(ex.status())
                .header("Retry-After", Long.toString(ex.retryAfterSeconds()))
                .body(body);
    }
}
