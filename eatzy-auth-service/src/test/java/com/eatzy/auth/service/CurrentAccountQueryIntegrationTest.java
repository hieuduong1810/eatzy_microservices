package com.eatzy.auth.service;

import com.eatzy.auth.controller.AuthController;
import com.eatzy.auth.domain.*;
import com.eatzy.auth.mapper.UserMapper;
import com.eatzy.auth.repository.*;
import com.eatzy.auth.util.SecurityUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import java.util.*;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** Real committed SQL and controller response; the authenticated JWT stands in for prior filter validation. */
@SpringJUnitConfig({RefreshTokenIntegrationTest.TestConfiguration.class, AuthResponseSnapshot.class})
class CurrentAccountQueryIntegrationTest {
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired PermissionRepository permissions;
    @Autowired AddressRepository addresses;
    @Autowired UserService userService;
    @Autowired AuthResponseSnapshot responses;
    @Autowired EntityManagerFactory emf;
    User user;
    Role role;
    Permission grant;
    AuthController controller;
    Statistics stats;
    final String email = "current-account@example.test";

    @BeforeEach void seed() {
        SecurityContextHolder.clearContext();
        addresses.deleteAll(); users.deleteAll(); roles.deleteAll(); permissions.deleteAll();
        grant = permissions.saveAndFlush(new Permission("Synthetic grant", "/synthetic", "GET", "SYNTHETIC"));
        role = new Role(); role.setName("CUSTOMER"); role.setActive(true); role.setDescription("Synthetic role");
        role.setPermissions(new ArrayList<>(List.of(grant))); role = roles.saveAndFlush(role);
        user = users.saveAndFlush(User.builder().name("Synthetic account").email(email)
                .password("SYNTHETIC_PASSWORD").refreshToken("SYNTHETIC_REFRESH_" + "x".repeat(10000))
                .sessionId(UUID.randomUUID().toString()).isActive(true).role(role).build());
        var jwt = Jwt.withTokenValue("synthetic-decoded-access").header("alg", "none").subject(email)
                .claim("token_use", "access").claim("user", Map.of("id", user.getId()))
                .claim("permission", List.of("ROLE_CUSTOMER")).claim("session_id", user.getSessionId()).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
        controller = new AuthController(mock(AuthenticationManagerBuilder.class), mock(SecurityUtil.class), userService,
                new UserMapper(), mock(PasswordEncoder.class), mock(RegistrationService.class),
                mock(AccountSessionService.class), mock(AuthAdmissionService.class), responses);
        stats = emf.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true); stats.clear();
    }

    @AfterEach void cleanup() {
        SecurityContextHolder.clearContext(); stats.setStatisticsEnabled(false);
        addresses.deleteAll(); users.deleteAll(); roles.deleteAll(); permissions.deleteAll();
    }

    @Test void accountResponseUsesTwoQueriesWithoutHydratingUserOrSensitiveProfiles() throws Exception {
        var result = controller.getAccount().getBody();
        assertThat(result.getUser().getId()).isEqualTo(user.getId());
        assertThat(result.getUser().getEmail()).isEqualTo(email);
        assertThat(result.getUser().getRole().getPermissions()).hasSize(1);
        var json = new ObjectMapper().findAndRegisterModules().writeValueAsString(result);
        assertThat(json).contains("Synthetic grant", "Synthetic role", "apiPath", "createdAt")
                .doesNotContain("SYNTHETIC_PASSWORD", "SYNTHETIC_REFRESH", "sessionId", "customerProfile", "driverProfile", "hibernateLazyInitializer");
        assertThat(stats.getPrepareStatementCount()).as("current account SQL, excluding prior JWT validation").isLessThanOrEqualTo(2);
        assertThat(stats.getEntityStatistics(User.class.getName()).getLoadCount()).isZero();
        assertThat(stats.getEntityStatistics(CustomerProfile.class.getName()).getLoadCount()).isZero();
        assertThat(stats.getEntityStatistics(DriverProfile.class.getName()).getLoadCount()).isZero();
    }

    @ParameterizedTest @ValueSource(strings = {"inactive", "blocked", "role-inactive", "role-missing", "session-replaced", "missing"})
    void stateChangedAfterTokenValidationCannotProduceAnAuthorizedAccount(String mutation) {
        switch (mutation) {
            case "inactive" -> { user.setIsActive(false); users.saveAndFlush(user); }
            case "blocked" -> { user.setAccountBlocked(true); users.saveAndFlush(user); }
            case "role-inactive" -> { role.setActive(false); roles.saveAndFlush(role); }
            case "role-missing" -> { user.setRole(null); users.saveAndFlush(user); }
            case "session-replaced" -> { user.setSessionId(UUID.randomUUID().toString()); users.saveAndFlush(user); }
            case "missing" -> users.deleteById(user.getId());
        }
        assertThatThrownBy(controller::getAccount).isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("401");
    }

    @Test void reusedEmailAfterTokenValidationCannotDiscloseAnotherAccountsResponse() {
        user.setEmail("renamed-account@example.test"); users.saveAndFlush(user);
        var replacement = users.saveAndFlush(User.builder().email(email).name("Other identity")
                .password("synthetic").sessionId(UUID.randomUUID().toString()).isActive(true).role(role).build());
        assertThat(replacement.getId()).isNotEqualTo(user.getId());
        assertThatThrownBy(controller::getAccount).isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("401");
    }

    @Test void responseDoesNotCacheChangedGrantMetadataAcrossRequests() {
        assertThat(controller.getAccount().getBody().getUser().getRole().getPermissions().get(0).getName()).isEqualTo("Synthetic grant");
        grant.setName("Changed grant"); permissions.saveAndFlush(grant);
        assertThat(controller.getAccount().getBody().getUser().getRole().getPermissions().get(0).getName()).isEqualTo("Changed grant");
    }
}
