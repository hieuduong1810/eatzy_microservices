package com.eatzy.common.exception;

import com.eatzy.common.config.FormatRestResponse;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class GlobalExceptionTest {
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
