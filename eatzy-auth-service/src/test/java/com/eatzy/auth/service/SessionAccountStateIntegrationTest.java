package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.auth.domain.DriverProfile;
import com.eatzy.auth.domain.Role;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.*;
import com.eatzy.auth.util.SessionAccessValidator;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@SpringJUnitConfig(RefreshTokenIntegrationTest.TestConfiguration.class)
@Transactional
class SessionAccountStateIntegrationTest {
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired DriverProfileRepository drivers;
    @Autowired EntityManager entityManager;

    @Test
    void sessionValidationUsesOneFlatSqlWithoutLoadingAnyUserRoleOrKycEntities() throws Exception {
        var role = roles.findByNameIgnoreCase("DRIVER");
        if (role == null) {
            role = new Role();
            role.setName("DRIVER");
        }
        role.setActive(true);
        role = roles.saveAndFlush(role);
        var user =
                users.saveAndFlush(
                        User.builder()
                                .email(UUID.randomUUID() + "@example.test")
                                .name("Synthetic driver")
                                .password("SYNTHETIC_PASSWORD")
                                .refreshToken("SYNTHETIC_REFRESH")
                                .sessionId("SYNTHETIC_SESSION")
                                .role(role)
                                .isActive(true)
                                .build());
        drivers.saveAndFlush(
                DriverProfile.builder()
                        .user(user)
                        .status("AVAILABLE")
                        .nationalIdFront("SYNTHETIC_KYC")
                        .build());
        entityManager.clear();
        var stats =
                entityManager
                        .getEntityManagerFactory()
                        .unwrap(org.hibernate.SessionFactory.class)
                        .getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        var state = users.accountState(user.getEmail()).orElseThrow();
        assertThat(state.id()).isEqualTo(user.getId());
        assertThat(state.roleName()).isEqualTo("DRIVER");
        var token =
                Jwt.withTokenValue("synthetic")
                        .header("alg", "none")
                        .subject(user.getEmail())
                        .claim("token_use", "access")
                        .claim("session_id", "SYNTHETIC_SESSION")
                        .claim("user", Map.of("id", user.getId()))
                        .claim("permission", List.of("ROLE_DRIVER"))
                        .build();
        assertThatCode(() -> SessionAccessValidator.validateAccount(token, state))
                .doesNotThrowAnyException();
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
        assertThat(stats.getEntityLoadCount()).isZero();
        var json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(state);
        assertThat(json)
                .doesNotContain(
                        "SYNTHETIC_PASSWORD",
                        "SYNTHETIC_REFRESH",
                        "SYNTHETIC_KYC",
                        "SYNTHETIC_SESSION");
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    void missingRoleAndMissingAccountFailClosedWithoutLazyEntityLoads() {
        var user =
                users.saveAndFlush(
                        User.builder()
                                .email(UUID.randomUUID() + "@example.test")
                                .password("synthetic")
                                .sessionId("SYNTHETIC_SESSION")
                                .isActive(true)
                                .build());
        entityManager.clear();
        var state = users.accountState(user.getEmail()).orElseThrow();
        assertThat(state.roleActive()).isNull();
        var token =
                Jwt.withTokenValue("synthetic")
                        .header("alg", "none")
                        .subject(user.getEmail())
                        .claim("token_use", "access")
                        .claim("session_id", "SYNTHETIC_SESSION")
                        .claim("user", Map.of("id", user.getId()))
                        .claim("permission", List.of())
                        .build();
        assertThatThrownBy(() -> SessionAccessValidator.validateAccount(token, state))
                .isInstanceOf(org.springframework.security.oauth2.jwt.BadJwtException.class);
        assertThat(users.accountState(UUID.randomUUID() + "@example.test")).isEmpty();
    }
}
