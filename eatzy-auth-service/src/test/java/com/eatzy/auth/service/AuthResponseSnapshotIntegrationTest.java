package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.auth.controller.AuthController;
import com.eatzy.auth.domain.Permission;
import com.eatzy.auth.domain.Role;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.domain.res.ResLoginDTO;
import com.eatzy.auth.mapper.UserMapper;
import com.eatzy.auth.repository.PermissionRepository;
import com.eatzy.auth.repository.RoleRepository;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.auth.util.SecurityUtil;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@SpringJUnitConfig({
    RefreshTokenIntegrationTest.TestConfiguration.class,
    AccountSessionService.class,
    AuthResponseSnapshot.class
})
@Transactional
class AuthResponseSnapshotIntegrationTest {
    @Autowired AuthResponseSnapshot responses;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired PermissionRepository permissions;
    @Autowired AccountSessionService sessions;
    @Autowired UserService userService;
    @Autowired EntityManager entityManager;

    private User fixture() {
        var permission =
                permissions.saveAndFlush(
                        new Permission(
                                "Synthetic permission",
                                "/synthetic/" + UUID.randomUUID(),
                                "GET",
                                "SYNTHETIC"));
        var role = new Role();
        role.setName("CUSTOMER");
        role.setActive(true);
        role.setDescription("Synthetic role");
        role.setPermissions(new ArrayList<>(List.of(permission)));
        role = roles.saveAndFlush(role);
        var user =
                users.saveAndFlush(
                        User.builder()
                                .email(UUID.randomUUID() + "@example.test")
                                .name("Synthetic user")
                                .password("SYNTHETIC_PASSWORD")
                                .isActive(true)
                                .role(role)
                                .build());
        entityManager.clear();
        return users.findByEmail(user.getEmail());
    }

    @Test
    void loginRoleResponseMustSerializeAfterSessionRotationClearsThePersistenceContext()
            throws Exception {
        var loaded = fixture();
        assertThat(org.hibernate.Hibernate.isInitialized(loaded.getRole().getPermissions()))
                .isFalse();
        var dto = new ResLoginDTO();
        dto.setUser(responses.create(loaded));
        dto.setAccessToken("synthetic-access");
        assertThat(sessions.open(loaded.getEmail(), "SYNTHETIC_REFRESH")).isNotNull();
        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(dto);
        assertThat(json)
                .contains(
                        "Synthetic permission",
                        "access_token",
                        "Synthetic role",
                        "createdAt",
                        "apiPath")
                .doesNotContain(
                        "SYNTHETIC_PASSWORD",
                        "SYNTHETIC_REFRESH",
                        "hibernateLazyInitializer",
                        "sessionId",
                        "version");
    }

    @Test
    void snapshotDoesNotShareManagedRoleOrPermissionObjects() {
        var loaded = fixture();
        var snapshot = responses.create(loaded);
        assertThat(snapshot.getRole()).isNotSameAs(loaded.getRole());
        assertThat(snapshot.getRole().getPermissions().get(0))
                .isNotSameAs(loaded.getRole().getPermissions().get(0));
        snapshot.getRole().setDescription("client snapshot change");
        snapshot.getRole().getPermissions().get(0).setName("client snapshot change");
        entityManager.flush();
        entityManager.clear();
        var actual = roles.findWithPermissionsById(loaded.getRole().getId()).orElseThrow();
        assertThat(actual.getDescription()).isEqualTo("Synthetic role");
        assertThat(actual.getPermissions().get(0).getName()).isEqualTo("Synthetic permission");
    }

    @Test
    void roleDisabledAfterUserReadCannotProduceAnActiveResponse() {
        var loaded = fixture();
        var role = roles.findById(loaded.getRole().getId()).orElseThrow();
        role.setActive(false);
        roles.saveAndFlush(role);
        assertThatThrownBy(() -> responses.create(loaded))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("401");
    }

    @Test
    void actualLoginControllerSerializesRoleAfterRealSessionWrite() throws Exception {
        var loaded = fixture();
        var builder = mock(AuthenticationManagerBuilder.class);
        var manager = mock(AuthenticationManager.class);
        when(builder.getObject()).thenReturn(manager);
        when(manager.authenticate(any()))
                .thenReturn(
                        new UsernamePasswordAuthenticationToken(
                                loaded.getEmail(), null, List.of()));
        var security = mock(SecurityUtil.class);
        when(security.createRefreshToken(eq(loaded.getEmail()), any()))
                .thenReturn("SYNTHETIC_REFRESH");
        when(security.createAccessToken(eq(loaded.getEmail()), any(), anyString()))
                .thenReturn("synthetic-access");
        var controller =
                new AuthController(
                        builder,
                        security,
                        userService,
                        new UserMapper(),
                        mock(PasswordEncoder.class),
                        mock(RegistrationService.class),
                        sessions,
                        mock(AuthAdmissionService.class),
                        responses);
        org.springframework.test.util.ReflectionTestUtils.setField(
                controller, "refreshTokenExpiration", 3600L);
        try {
            MockMvcBuilders.standaloneSetup(controller)
                    .setMessageConverters(
                            new MappingJackson2HttpMessageConverter(
                                    new ObjectMapper().findAndRegisterModules()))
                    .build()
                    .perform(
                            post("/api/v1/auth/login")
                                    .contentType(
                                            org.springframework.http.MediaType.APPLICATION_JSON)
                                    .content(
                                            "{\"username\":\""
                                                    + loaded.getEmail()
                                                    + "\",\"password\":\"synthetic-password\"}"))
                    .andExpect(status().isOk())
                    .andExpect(
                            header().string(
                                            "Set-Cookie",
                                            org.hamcrest.Matchers.containsString("HttpOnly")))
                    .andExpect(jsonPath("$.access_token").value("synthetic-access"))
                    .andExpect(
                            jsonPath("$.user.role.permissions[0].name")
                                    .value("Synthetic permission"))
                    .andExpect(jsonPath("$.user.password").doesNotExist());
            assertThat(users.findByEmail(loaded.getEmail()).getSessionId()).isNotBlank();
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }
}
