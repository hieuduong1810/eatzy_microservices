package com.eatzy.auth.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.auth.mapper.UserMapper;
import com.eatzy.auth.service.*;
import com.eatzy.auth.util.SecurityUtil;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AuthAdmissionHttpTest {
    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"/api/v1/auth/login", "/api/v1/auth/register"})
    void oversizedPublicJsonCannotReachHashingAuthenticationOrDatabase(String path) throws Exception {
        var authentication = mock(AuthenticationManagerBuilder.class);
        var users = mock(UserService.class);
        var encoder = mock(PasswordEncoder.class);
        var registration = mock(RegistrationService.class);
        var controller = new AuthController(authentication, mock(SecurityUtil.class), users,
                new UserMapper(), encoder, registration, mock(AccountSessionService.class),
                mock(AuthAdmissionService.class), mock(AuthResponseSnapshot.class));
        http(controller)
                .addFilters(new com.eatzy.auth.web.AnonymousAuthBodyLimitFilter())
                .build().perform(post(path).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + "x".repeat(70_000) + "\"}"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.statusCode").value(413));
        verifyNoInteractions(authentication, users, encoder, registration);
    }
    private static org.springframework.test.web.servlet.setup.StandaloneMockMvcBuilder http(
            Object controller) {
        // Match the explicitly retained Boot 4 Jackson 2 wire contract, rather than MockMvc's
        // Jackson 3 default.
        return MockMvcBuilders.standaloneSetup(controller)
                .setMessageConverters(
                        new org.springframework.http.converter.json
                                .MappingJackson2HttpMessageConverter(
                                new com.fasterxml.jackson.databind.ObjectMapper()));
    }

    @Test
    void rejectedLoginNeverReachesPasswordAuthenticationAndHasRetryEnvelope() throws Exception {
        var admission = mock(AuthAdmissionService.class);
        var authentication = mock(AuthenticationManagerBuilder.class);
        doThrow(new AuthAdmissionException(429, 60))
                .when(admission)
                .requireIdentity(AuthAdmissionService.Action.LOGIN, "user@example.test");
        var controller =
                new AuthController(
                        authentication,
                        mock(SecurityUtil.class),
                        mock(UserService.class),
                        new UserMapper(),
                        mock(PasswordEncoder.class),
                        mock(RegistrationService.class),
                        mock(AccountSessionService.class),
                        admission,
                        mock(AuthResponseSnapshot.class));
        http(controller)
                .setControllerAdvice(new AuthAdmissionAdvice())
                .build()
                .perform(
                        post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"username\":\"user@example.test\",\"password\":\"test-only\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.statusCode").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"));
        verifyNoInteractions(authentication);
    }

    @Test
    void unavailableQuotaStopsRegistrationBeforeHashingOrDatabase() throws Exception {
        var admission = mock(AuthAdmissionService.class);
        var users = mock(UserService.class);
        var encoder = mock(PasswordEncoder.class);
        doThrow(new AuthAdmissionException(503, 5))
                .when(admission)
                .requireIdentity(AuthAdmissionService.Action.REGISTER, "user@example.test");
        var controller =
                new AuthController(
                        mock(AuthenticationManagerBuilder.class),
                        mock(SecurityUtil.class),
                        users,
                        new UserMapper(),
                        encoder,
                        mock(RegistrationService.class),
                        mock(AccountSessionService.class),
                        admission,
                        mock(AuthResponseSnapshot.class));
        http(controller)
                .setControllerAdvice(new AuthAdmissionAdvice())
                .build()
                .perform(
                        post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"email\":\"user@example.test\",\"password\":\"test-only\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(jsonPath("$.statusCode").value(503));
        verifyNoInteractions(users, encoder);
    }

    @ParameterizedTest
    @CsvSource({"/api/v1/email/verify-otp,VERIFY", "/api/v1/email/resend,RESEND"})
    void rejectedOtpCannotReachDatabaseOrDelivery(String path, AuthAdmissionService.Action action)
            throws Exception {
        var admission = mock(AuthAdmissionService.class);
        var verification = mock(EmailVerificationService.class);
        doThrow(new AuthAdmissionException(429, 900))
                .when(admission)
                .requireIdentity(action, "user@example.test");
        http(new EmailVerificationController(verification, admission))
                .setControllerAdvice(new AuthAdmissionAdvice())
                .build()
                .perform(
                        post(path)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        action == AuthAdmissionService.Action.VERIFY
                                                ? "{\"email\":\"user@example.test\",\"otpCode\":\"123456\"}"
                                                : "{\"email\":\"user@example.test\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "900"));
        verifyNoInteractions(verification);
    }
}
