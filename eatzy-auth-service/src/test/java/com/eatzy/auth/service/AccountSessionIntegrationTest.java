package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.auth.domain.*;
import com.eatzy.auth.repository.*;
import com.eatzy.auth.util.SessionAccessValidator;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.*;

@SpringJUnitConfig({
    RefreshTokenIntegrationTest.TestConfiguration.class,
    AccountSessionService.class
})
class AccountSessionIntegrationTest {
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired AccountSessionService sessions;
    @Autowired UserService service;
    User user;

    @BeforeEach
    void setup() {
        users.deleteAll();
        roles.deleteAll();
        var role = new Role();
        role.setName("CUSTOMER");
        role.setActive(true);
        roles.saveAndFlush(role);
        user =
                users.saveAndFlush(
                        User.builder()
                                .email("session@invalid.test")
                                .password("synthetic-only")
                                .role(role)
                                .isActive(true)
                                .build());
    }

    Jwt token(String session) {
        return Jwt.withTokenValue("synthetic")
                .header("alg", "RS256")
                .subject(user.getEmail())
                .claim("token_use", "access")
                .claim("user", Map.of("id", user.getId()))
                .claim("permission", List.of("ROLE_CUSTOMER"))
                .claim("session_id", session)
                .build();
    }

    User current() {
        return users.findByEmail(user.getEmail());
    }

    @Test
    void logoutRevokesAccessAndRefreshAndOldLogoutCannotCloseANewerLogin() {
        String first = sessions.open(user.getEmail(), "refresh-one");
        assertThatCode(() -> SessionAccessValidator.validate(token(first), current()))
                .doesNotThrowAnyException();
        String second = sessions.open(user.getEmail(), "refresh-two");
        sessions.revoke(user.getEmail(), first);
        assertThat(current().getSessionId()).isEqualTo(second);
        assertThatThrownBy(() -> SessionAccessValidator.validate(token(first), current()))
                .isInstanceOf(BadJwtException.class);
        sessions.revoke(user.getEmail(), second);
        assertThat(current().getRefreshToken()).isNull();
        assertThatThrownBy(() -> SessionAccessValidator.validate(token(second), current()))
                .isInstanceOf(BadJwtException.class);
        assertThat(service.rotateRefreshToken(user.getId(), "refresh-two", "refresh-three"))
                .isFalse();
    }

    @Test
    void rotatingRefreshPreservesAccessSessionButDeactivationAndReactivationDoNotRestoreIt() {
        String session = sessions.open(user.getEmail(), "refresh-one");
        assertThat(service.rotateRefreshToken(user.getId(), "refresh-one", "refresh-two")).isTrue();
        assertThat(current().getSessionId()).isEqualTo(session);
        service.setUserActiveStatus(user.getId(), false);
        service.setUserActiveStatus(user.getId(), true);
        assertThat(current().getSessionId()).isNull();
        assertThatThrownBy(() -> SessionAccessValidator.validate(token(session), current()))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void inactiveAccountCannotOpenSessionAndLegacyTokenCannotBorrowNewSession() {
        String session = sessions.open(user.getEmail(), "refresh-one");
        var legacy =
                Jwt.withTokenValue("legacy")
                        .header("alg", "RS256")
                        .claim("token_use", "access")
                        .claim("permission", List.of("ROLE_CUSTOMER"))
                        .build();
        assertThatThrownBy(() -> SessionAccessValidator.validate(legacy, current()))
                .isInstanceOf(BadJwtException.class);
        service.setUserActiveStatus(user.getId(), false);
        assertThat(sessions.open(user.getEmail(), "refresh-two")).isNull();
        assertThatThrownBy(() -> SessionAccessValidator.validate(token(session), current()))
                .isInstanceOf(BadJwtException.class);
    }
}
