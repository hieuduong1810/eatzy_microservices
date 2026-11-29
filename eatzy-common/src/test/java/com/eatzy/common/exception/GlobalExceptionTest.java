package com.eatzy.common.exception;

import com.eatzy.common.config.FormatRestResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.sql.SQLException;
import java.util.stream.Stream;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class GlobalExceptionTest {
    static Stream<Exception> snapshotConflicts() {
        return Stream.of(
                new SQLException("SQL and private values must not be returned", "HY000", 1020),
                new RuntimeException("JPA failure", new RuntimeException("Hibernate failure",
                        new SQLException("Record changed", "HY000", 1020))));
    }

    @ParameterizedTest
    @MethodSource("snapshotConflicts")
    void snapshotConflictIsReportedAsConflictWithoutLeakingSql(Exception failure) throws Exception {
        standaloneSetup(new FailureController(failure))
                .setControllerAdvice(new GlobalException(), new FormatRestResponse()).build()
                .perform(get("/database-failure"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.statusCode").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value(
                        "Data changed concurrently or conflicts with an existing record"))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void unrelatedDatabaseErrorsMustNotBeDisguisedAsSnapshotConflicts() throws Exception {
        standaloneSetup(new FailureController(new SQLException("Record changed", "HY000", 1146)))
                .setControllerAdvice(new GlobalException(), new FormatRestResponse()).build()
                .perform(get("/database-failure"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"));
    }

    @RestController
    static class FailureController {
        private final Exception failure;
        FailureController(Exception failure) { this.failure = failure; }
        @GetMapping("/database-failure")
        Object failure() throws Exception { throw failure; }
    }

    @Test
    void ownershipDenialReturnsForbiddenWithExistingEnvelope() throws Exception {
        standaloneSetup(new DeniedController())
                .setControllerAdvice(new GlobalException(), new FormatRestResponse()).build()
                .perform(get("/denied"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.statusCode").value(403))
                .andExpect(jsonPath("$.error").value("Permission error occurs..."))
                .andExpect(jsonPath("$.message").value("Not your resource"));
    }

    @RestController
    static class DeniedController {
        @GetMapping("/denied")
        Object denied() { throw new AccessDeniedException("Not your resource"); }
    }
}
