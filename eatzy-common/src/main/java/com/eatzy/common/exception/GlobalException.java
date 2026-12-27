package com.eatzy.common.exception;

import com.eatzy.common.dto.RestResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalException {
    @ExceptionHandler({
        org.springframework.web.HttpRequestMethodNotSupportedException.class,
        org.springframework.web.HttpMediaTypeNotSupportedException.class
    })
    public ResponseEntity<RestResponse<Object>> handleProtocol(Exception ex) {
        var protocol = (org.springframework.web.ErrorResponse) ex;
        int status = protocol.getStatusCode().value();
        RestResponse<Object> res = new RestResponse<>();
        res.setStatusCode(status);
        res.setError(status == 405 ? "Method Not Allowed" : "Unsupported Media Type");
        res.setMessage(
                status == 405
                        ? "HTTP method is not supported for this endpoint"
                        : "Request Content-Type is not supported");
        return ResponseEntity.status(protocol.getStatusCode())
                .headers(protocol.getHeaders())
                .body(res);
    }

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<Void> handleNotAcceptable(
            org.springframework.web.HttpMediaTypeNotAcceptableException ex) {
        // The caller rejected the available response types; do not force a JSON error body.
        return ResponseEntity.status(406).headers(ex.getHeaders()).build();
    }

    @ExceptionHandler(
            org.springframework.web.context.request.async.AsyncRequestNotUsableException.class)
    public void handleDisconnectedClient(
            org.springframework.web.context.request.async.AsyncRequestNotUsableException ex) {
        org.slf4j.LoggerFactory.getLogger(GlobalException.class)
                .debug("Client connection closed before response completed");
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<RestResponse<Object>> handleTooLarge(
            org.springframework.web.multipart.MaxUploadSizeExceededException ex) {
        RestResponse<Object> res = new RestResponse<>();
        res.setStatusCode(413);
        res.setError("Payload Too Large");
        res.setMessage("This file is too large");
        return ResponseEntity.status(413).body(res);
    }

    @ExceptionHandler({
        org.springframework.web.multipart.support.MissingServletRequestPartException.class,
        IllegalArgumentException.class,
        org.springframework.http.converter.HttpMessageNotReadableException.class,
        org.springframework.web.bind.MissingRequestValueException.class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
        jakarta.validation.ConstraintViolationException.class
    })
    public ResponseEntity<RestResponse<Object>> handleInvalidInput(Exception ex) {
        RestResponse<Object> res = new RestResponse<>();
        res.setStatusCode(400);
        res.setError("Invalid request");
        res.setMessage("Request fields, types or required headers are invalid");
        return ResponseEntity.badRequest().body(res);
    }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<RestResponse<Object>> handleStatus(
            org.springframework.web.server.ResponseStatusException ex) {
        RestResponse<Object> res = new RestResponse<>();
        res.setStatusCode(ex.getStatusCode().value());
        res.setError("Request failed");
        res.setMessage(ex.getReason());
        return ResponseEntity.status(ex.getStatusCode()).headers(ex.getHeaders()).body(res);
    }

    @ExceptionHandler({
        org.springframework.dao.OptimisticLockingFailureException.class,
        org.springframework.dao.PessimisticLockingFailureException.class,
        org.springframework.dao.DataIntegrityViolationException.class
    })
    public ResponseEntity<RestResponse<Object>> handleConflict(Exception ex) {
        RestResponse<Object> res = new RestResponse<>();
        res.setStatusCode(409);
        res.setError("Conflict");
        res.setMessage("Data changed concurrently or conflicts with an existing record");
        return ResponseEntity.status(409).body(res);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<RestResponse<Object>> handleAllException(Exception ex) {
        // Hibernate can wrap MariaDB ER_CHECKREAD as JpaSystemException rather than a
        // Spring locking exception. Classify the vendor code, never the SQL/error text.
        if (isSnapshotConflict(ex)) return handleConflict(ex);
        // Spring Filter is optional (and absent from Gateway). Recognize its parser exception
        // without adding servlet filter auto-configuration to every common consumer.
        Throwable syntaxCause = ex;
        for (int depth = 0; syntaxCause != null && depth < 32; depth++, syntaxCause = syntaxCause.getCause()) {
            if (syntaxCause.getClass().getName().equals("com.turkraft.springfilter.parser.InvalidSyntaxException")) {
                return handleInvalidInput(ex);
            }
        }
        RestResponse<Object> res = new RestResponse<Object>();
        res.setStatusCode(HttpStatus.INTERNAL_SERVER_ERROR.value());
        org.slf4j.LoggerFactory.getLogger(GlobalException.class)
                .error("Unhandled request failure", ex);
        res.setMessage("An unexpected error occurred");
        res.setError("Internal Server Error");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(res);
    }

    private boolean isSnapshotConflict(Throwable failure) {
        for (int depth = 0; failure != null && depth < 32; depth++, failure = failure.getCause()) {
            if (failure instanceof java.sql.SQLException sql
                    && sql.getErrorCode() == 1020
                    && "HY000".equals(sql.getSQLState())) return true;
        }
        return false;
    }

    @ExceptionHandler(
            value = {
                UsernameNotFoundException.class,
                BadCredentialsException.class,
                IdInvalidException.class
            })
    public ResponseEntity<RestResponse<Object>> handleIdException(Exception ex) {
        RestResponse<Object> res = new RestResponse<Object>();
        res.setStatusCode(HttpStatus.BAD_REQUEST.value());
        res.setError("Exception occurs...");
        res.setMessage(ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(res);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<RestResponse<Object>> validationError(
            MethodArgumentNotValidException ex) {
        BindingResult bindingResult = ex.getBindingResult();

        RestResponse<Object> res = new RestResponse<Object>();
        res.setStatusCode(HttpStatus.BAD_REQUEST.value());
        res.setError(ex.getBody().getDetail());

        List<String> errors =
                bindingResult.getAllErrors().stream()
                        .map(
                                error ->
                                        error.getDefaultMessage() == null
                                                ? "Invalid request"
                                                : error.getDefaultMessage())
                        .collect(Collectors.toList());
        res.setMessage(
                errors.isEmpty()
                        ? "Request validation failed"
                        : errors.size() > 1 ? errors : errors.get(0));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(res);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<RestResponse<Object>> handleNoResourceFoundException(
            NoResourceFoundException ex) {
        RestResponse<Object> res = new RestResponse<Object>();
        res.setStatusCode(HttpStatus.NOT_FOUND.value());
        res.setMessage(ex.getMessage());
        res.setError("404 Not Found. URL may not exist.....");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(res);
    }

    @ExceptionHandler(
            value = {
                PermissionException.class,
                org.springframework.security.access.AccessDeniedException.class
            })
    public ResponseEntity<RestResponse<Object>> handlePermissionException(Exception ex) {
        RestResponse<Object> res = new RestResponse<Object>();
        res.setStatusCode(HttpStatus.FORBIDDEN.value());
        res.setMessage(ex.getMessage());
        res.setError("Permission error occurs...");
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(res);
    }
}
