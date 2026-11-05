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

    @Test
    void successfulRotationPreservesSecureCookieAndJsonContract() throws Exception {
        when(security.createAccessToken(eq(user.getEmail()), any(), eq(user.getSessionId())))
                .thenReturn("new-access");
        when(security.createRefreshToken(eq(user.getEmail()), any())).thenReturn("new-refresh");
        when(users.rotateRefreshToken(1L, "old-token", "new-refresh")).thenReturn(true);

        var response = controller.getRefreshToken("old-token");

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

        assertThatThrownBy(() -> controller.getRefreshToken("old-token"))
                .isInstanceOf(IdInvalidException.class)
                .hasMessage("Refresh token is no longer valid");
        verify(users, never()).updateUserToken(any(), any());
    }

    @Test
    void inactiveOrUnknownActiveStateCannotRefresh() {
        for (Boolean active : new Boolean[] {false, null}) {
            user.setIsActive(active);
            assertThatThrownBy(() -> controller.getRefreshToken("old-token"))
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
        assertThatThrownBy(() -> controller.getRefreshToken("old-token"))
                .isInstanceOf(IdInvalidException.class);
        verify(users, never()).rotateRefreshToken(anyLong(), anyString(), anyString());
    }

    @Test
    void currentAccountRejectsDeactivatedUserEvenWithAnUnexpiredAccessToken() {
        org.springframework.security.core.context.SecurityContextHolder.getContext()
                .setAuthentication(
                        new org.springframework.security.authentication
                                .UsernamePasswordAuthenticationToken("audit@example.test", null));
        user.setIsActive(false);
        assertThatThrownBy(controller::getAccount).hasMessageContaining("401");
    }

    @Test
    void currentAccountRejectsDisabledRolesAndUnknownUsers() {
        org.springframework.security.core.context.SecurityContextHolder.getContext()
                .setAuthentication(
                        new org.springframework.security.authentication
                                .UsernamePasswordAuthenticationToken("audit@example.test", null));
        var role = new com.eatzy.auth.domain.Role();
        role.setActive(false);
        user.setRole(role);
        assertThatThrownBy(controller::getAccount).hasMessageContaining("401");
        when(users.handleGetUserByUsername("audit@example.test")).thenReturn(null);
        assertThatThrownBy(controller::getAccount).hasMessageContaining("401");
    }
}
