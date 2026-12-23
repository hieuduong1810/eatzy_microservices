package com.eatzy.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.eatzy.auth.domain.User;
import com.eatzy.auth.mapper.UserMapper;
import com.eatzy.auth.service.UserService;
import com.eatzy.auth.util.SecurityUtil;
import com.eatzy.common.exception.IdInvalidException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;

class AuthControllerTest {
    @org.junit.jupiter.api.AfterEach
    void clearContext() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    private final SecurityUtil security = mock(SecurityUtil.class);
    private final UserService users = mock(UserService.class);
    private final com.eatzy.auth.service.AuthResponseSnapshot responses =
            mock(com.eatzy.auth.service.AuthResponseSnapshot.class);
    private final AuthController controller =
            new AuthController(
                    mock(AuthenticationManagerBuilder.class),
                    security,
                    users,
                    new UserMapper(),
                    mock(PasswordEncoder.class),
                    mock(com.eatzy.auth.service.RegistrationService.class),
                    mock(com.eatzy.auth.service.AccountSessionService.class),
                    mock(com.eatzy.auth.service.AuthAdmissionService.class),
                    responses);
    private User user;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "refreshTokenExpiration", 3600L);
        when(security.checkValidRefreshToken("old-token"))
                .thenReturn(
                        Jwt.withTokenValue("old-token")
                                .header("alg", "RS256")
                                .subject("audit@example.test")
                                .build());
        user =
                User.builder()
                        .id(1L)
                        .email("audit@example.test")
                        .name("Audit")
                        .isActive(true)
                        .sessionId("11111111-1111-1111-1111-111111111111")
                        .refreshToken("old-token")
                        .build();
        var role = new com.eatzy.auth.domain.Role();
        role.setName("CUSTOMER");
        role.setActive(true);
        user.setRole(role);
        when(users.handleGetUserByUsername("audit@example.test")).thenReturn(user);
        when(responses.create(user))
                .thenAnswer(
                        invocation ->
                                new com.eatzy.auth.domain.res.ResLoginDTO()
                                .new UserLogin(
                                        user.getId(),
                                        user.getEmail(),
                                        user.getName(),
                                        user.getRole()));
    }

    private org.springframework.mock.web.MockHttpServletRequest refreshRequest() {
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setCookies(new jakarta.servlet.http.Cookie("refresh_token", "old-token"));
        return request;
    }

    @Test
    void refreshSelectsOnlyTheRequestedAppAndRotatesItsCookie() throws Exception {
        var request = refreshRequest();
        request.setCookies(
                new jakarta.servlet.http.Cookie("refresh_token", "legacy-other-account"),
                new jakarta.servlet.http.Cookie("refresh_token_driver", "driver-other-account"),
                new jakarta.servlet.http.Cookie("refresh_token_customer", "old-token"));
        when(security.createAccessToken(eq(user.getEmail()), any(), eq(user.getSessionId())))
                .thenReturn("new-access");
        when(security.createRefreshToken(eq(user.getEmail()), any())).thenReturn("new-refresh");
        when(users.rotateRefreshToken(1L, "old-token", "new-refresh")).thenReturn(true);

        var response = controller.getRefreshToken(request, "customer");

        assertThat(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE))
                .startsWith("refresh_token_customer=new-refresh;")
                .contains("HttpOnly", "Secure", "Path=/", "Max-Age=3600");
        verify(security).checkValidRefreshToken("old-token");
        verify(security, never()).checkValidRefreshToken("legacy-other-account");
        verify(security, never()).checkValidRefreshToken("driver-other-account");
    }

    @Test
    void missingAppCookieDoesNotUseLegacyCookieOrTouchSessions() {
        assertThatThrownBy(() -> controller.getRefreshToken(refreshRequest(), "driver"))
                .isInstanceOf(IdInvalidException.class)
                .hasMessageContaining("sign in again");
        verifyNoInteractions(security, users);
    }

    @Test
    void unknownContextIsRejectedBeforeLoginOrLogoutSideEffects() {
        assertThatThrownBy(() -> controller.login(new com.eatzy.auth.domain.req.ReqLoginDTO(), "DRIVER"))
                .isInstanceOf(IdInvalidException.class).hasMessage("Unknown app context");
        assertThatThrownBy(() -> controller.logout("unknown"))
                .isInstanceOf(IdInvalidException.class).hasMessage("Unknown app context");
    }

    @Test
    void httpRefreshResolvesHeaderAndCookieWithoutChangingTheBodyContract() throws Exception {
        when(security.createAccessToken(eq(user.getEmail()), any(), eq(user.getSessionId())))
                .thenReturn("new-access");
        when(security.createRefreshToken(eq(user.getEmail()), any())).thenReturn("new-refresh");
        when(users.rotateRefreshToken(1L, "old-token", "new-refresh")).thenReturn(true);
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller)
                .setMessageConverters(new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter(
                        new ObjectMapper())).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/v1/auth/refresh").header("X-Eatzy-App", "driver")
                        .cookie(new jakarta.servlet.http.Cookie("refresh_token_customer", "other"),
                                new jakarta.servlet.http.Cookie("refresh_token_driver", "old-token")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.startsWith("refresh_token_driver=new-refresh;")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.access_token").value("new-access"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.refresh_token").doesNotExist());
    }

    @Test
    void logoutDeletesOnlyRequestedCookieAndRevokesOnlyBearerSession() throws Exception {
        var jwt = Jwt.withTokenValue("access").header("alg", "RS256")
                .subject(user.getEmail()).claim("session_id", user.getSessionId()).build();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt));
        var response = controller.logout("driver");
        assertThat(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE))
                .startsWith("refresh_token_driver=;").contains("Max-Age=0", "HttpOnly", "Secure", "Path=/");
        var sessions = (com.eatzy.auth.service.AccountSessionService)
                ReflectionTestUtils.getField(controller, "sessions");
        verify(sessions).revoke(user.getEmail(), user.getSessionId());
    }

    @Test
    void loginSetsOnlyTheRequestedAppCookieWithoutChangingAccountRole() throws Exception {
        var builder = (AuthenticationManagerBuilder) ReflectionTestUtils.getField(controller, "authenticationManagerBuilder");
        var manager = mock(org.springframework.security.authentication.AuthenticationManager.class);
        when(builder.getObject()).thenReturn(manager);
        when(manager.authenticate(any())).thenReturn(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(user.getEmail(), null));
        var sessions = (com.eatzy.auth.service.AccountSessionService) ReflectionTestUtils.getField(controller, "sessions");
        when(sessions.open(user.getEmail(), "new-refresh")).thenReturn(user.getSessionId());
        when(security.createRefreshToken(eq(user.getEmail()), any())).thenReturn("new-refresh");
        when(security.createAccessToken(eq(user.getEmail()), any(), eq(user.getSessionId()))).thenReturn("new-access");
        var result = controller.login(new com.eatzy.auth.domain.req.ReqLoginDTO(user.getEmail(), "synthetic"), "driver");
        assertThat(result.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).startsWith("refresh_token_driver=new-refresh;")
                .contains("HttpOnly", "Secure", "Path=/", "Max-Age=3600");
        assertThat(result.getBody().getUser().getRole().getName()).isEqualTo("CUSTOMER");
    }

    @Test
    void successfulRotationPreservesSecureCookieAndJsonContract() throws Exception {
        when(security.createAccessToken(eq(user.getEmail()), any(), eq(user.getSessionId())))
                .thenReturn("new-access");
        when(security.createRefreshToken(eq(user.getEmail()), any())).thenReturn("new-refresh");
        when(users.rotateRefreshToken(1L, "old-token", "new-refresh")).thenReturn(true);

        var response = controller.getRefreshToken(refreshRequest(), null);

        assertThat(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE))
                .contains(
                        "refresh_token=new-refresh",
                        "Path=/",
                        "Max-Age=3600",
                        "Secure",
                        "HttpOnly");
        var json = new ObjectMapper().valueToTree(response.getBody());
        assertThat(json.get("access_token").asText()).isEqualTo("new-access");
        assertThat(json.get("user").get("id").asLong()).isEqualTo(1L);
        assertThat(json.has("refresh_token")).isFalse();
        verify(users, never()).updateUserToken(any(), any());
    }

    @Test
    void lostRotationRaceDoesNotReturnTokensOrSetCookie() {
        when(security.createRefreshToken(eq(user.getEmail()), any())).thenReturn("new-refresh");
        when(security.createAccessToken(eq(user.getEmail()), any(), eq(user.getSessionId())))
                .thenReturn("new-access");
        when(users.rotateRefreshToken(1L, "old-token", "new-refresh")).thenReturn(false);

        assertThatThrownBy(() -> controller.getRefreshToken(refreshRequest(), null))
                .isInstanceOf(IdInvalidException.class)
                .hasMessage("Refresh token is no longer valid");
        verify(users, never()).updateUserToken(any(), any());
    }

    @Test
    void inactiveOrUnknownActiveStateCannotRefresh() {
        for (Boolean active : new Boolean[] {false, null}) {
            user.setIsActive(active);
            assertThatThrownBy(() -> controller.getRefreshToken(refreshRequest(), null))
                    .isInstanceOf(IdInvalidException.class)
                    .hasMessage("User account is inactive");
        }
        verify(security, never()).createAccessToken(anyString(), any(), anyString());
        verify(security, never()).createRefreshToken(anyString(), any());
        verify(users, never()).rotateRefreshToken(anyLong(), anyString(), anyString());
    }

    @Test
    void replacedTokenCannotRefresh() {
        user.setRefreshToken("login-from-another-session");
        assertThatThrownBy(() -> controller.getRefreshToken(refreshRequest(), null))
                .isInstanceOf(IdInvalidException.class);
        verify(users, never()).rotateRefreshToken(anyLong(), anyString(), anyString());
    }

    // Current-account state/identity checks use committed JPA in CurrentAccountQueryIntegrationTest.
}
