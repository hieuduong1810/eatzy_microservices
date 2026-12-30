package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.auth.domain.Role;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.*;

@SpringJUnitConfig({
    RefreshTokenIntegrationTest.TestConfiguration.class,
    RoleWriteIntegrationTest.Extra.class
})
class UserRoleAssignmentIntegrationTest {
    @Autowired UserService service;

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("administrativeRoles")
    RoleService administration;

    @Autowired org.springframework.transaction.PlatformTransactionManager manager;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    Role customer, driver;
    User owner;

    @BeforeEach
    void setup() {
        customer = role("CUSTOMER");
        driver = role("DRIVER");
        owner =
                users.saveAndFlush(
                        User.builder()
                                .email(UUID.randomUUID() + "@example.test")
                                .password("synthetic")
                                .name("Original")
                                .role(customer)
                                .isActive(true)
                                .sessionId("original-session")
                                .refreshToken("original-refresh")
                                .build());
        as("ADMIN");
    }

    Role role(String name) {
        var role = new Role();
        role.setName(name);
        role.setActive(true);
        return roles.saveAndFlush(role);
    }

    void as(String role) {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new org.springframework.security.authentication
                                .UsernamePasswordAuthenticationToken(
                                "synthetic-actor",
                                "unused",
                                authorities(role)));
    }

    @AfterEach
    void clean() {
        SecurityContextHolder.clearContext();
        users.deleteById(owner.getId());
        roles.deleteById(customer.getId());
        roles.deleteById(driver.getId());
    }

    User patch(Long roleId) {
        var role = new Role();
        role.setId(roleId);
        return User.builder().id(owner.getId()).name("Changed").role(role).build();
    }

    void originalIsUnchanged() {
        var saved = users.findById(owner.getId()).orElseThrow();
        assertThat(saved.getName()).isEqualTo("Original");
        assertThat(saved.getRole().getId()).isEqualTo(customer.getId());
        assertThat(saved.getSessionId()).isEqualTo("original-session");
        assertThat(saved.getRefreshToken()).isEqualTo("original-refresh");
    }

    @Test
    void unknownRoleCannotNullTheRoleOrRevokeTheSession() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.handleUpdateUser(patch(999999999L)));
        originalIsUnchanged();
    }

    @Test
    void missingRoleIdCannotPartiallyUpdateAUser() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.handleUpdateUser(patch(null)));
        originalIsUnchanged();
    }

    @Test
    void nonAdminRoleChangeLeavesAllFieldsUntouched() {
        as("CUSTOMER");
        assertThatThrownBy(() -> service.handleUpdateUser(patch(driver.getId())))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        originalIsUnchanged();
    }

    @Test
    void unchangedRoleDoesNotLogTheUserOutDuringAnAdminProfileEdit() {
        service.handleUpdateUser(patch(customer.getId()));
        var saved = users.findById(owner.getId()).orElseThrow();
        assertThat(saved.getName()).isEqualTo("Changed");
        assertThat(saved.getSessionId()).isEqualTo("original-session");
        assertThat(saved.getRefreshToken()).isEqualTo("original-refresh");
    }

    @Test
    void aRealRoleChangeRevokesAccessAndRefreshSession() {
        service.handleUpdateUser(patch(driver.getId()));
        var saved = users.findById(owner.getId()).orElseThrow();
        assertThat(saved.getRole().getId()).isEqualTo(driver.getId());
        assertThat(saved.getSessionId()).isNull();
        assertThat(saved.getRefreshToken()).isNull();
    }

    Role rolePatch(boolean active, String name) {
        var role = new Role();
        role.setId(customer.getId());
        role.setName(name);
        role.setActive(active);
        return role;
    }

    @Test
    void disablingAndReenablingARoleCannotRestoreOldSessions() throws Exception {
        administration.updateRole(rolePatch(false, "CUSTOMER"));
        assertThat(users.findById(owner.getId()).orElseThrow().getSessionId()).isNull();
        administration.updateRole(rolePatch(true, "CUSTOMER"));
        var saved = users.findById(owner.getId()).orElseThrow();
        assertThat(saved.getRole().isActive()).isTrue();
        assertThat(saved.getSessionId()).isNull();
        assertThat(saved.getRefreshToken()).isNull();
    }

    @Test
    void renamingARoleAndChangingItBackCannotRestoreOldSessions() throws Exception {
        administration.updateRole(rolePatch(true, "Renamed-" + UUID.randomUUID()));
        administration.updateRole(rolePatch(true, "CUSTOMER"));
        assertThat(users.findById(owner.getId()).orElseThrow().getSessionId()).isNull();
        assertThat(users.findById(owner.getId()).orElseThrow().getRefreshToken()).isNull();
    }

    @Test
    void descriptionOnlyChangesKeepTheCurrentSession() throws Exception {
        var patch = rolePatch(true, "CUSTOMER");
        patch.setDescription("Updated description");
        administration.updateRole(patch);
        assertThat(users.findById(owner.getId()).orElseThrow().getSessionId())
                .isEqualTo("original-session");
    }

    @Test
    void rolledBackRoleChangeCannotRevokeUsersSeparately() {
        new org.springframework.transaction.support.TransactionTemplate(manager)
                .executeWithoutResult(
                        tx -> {
                            try {
                                administration.updateRole(rolePatch(false, "CUSTOMER"));
                            } catch (Exception e) {
                                throw new IllegalStateException(e);
                            }
                            tx.setRollbackOnly();
                        });
        originalIsUnchanged();
        assertThat(roles.findById(customer.getId()).orElseThrow().isActive()).isTrue();
    }

    /** A main administrator has every area. */
    private static List<SimpleGrantedAuthority> authorities(String role) {
        var names = new java.util.ArrayList<>(List.of("ROLE_" + role));
        if (role.equals("ADMIN"))
            for (var area : com.eatzy.common.security.AdminArea.values()) names.add(area.authority());
        return names.stream().map(SimpleGrantedAuthority::new).toList();
    }
}
