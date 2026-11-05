package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.auth.domain.Permission;
import com.eatzy.auth.domain.Role;
import com.eatzy.auth.repository.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;

@SpringJUnitConfig({
    RefreshTokenIntegrationTest.TestConfiguration.class,
    RoleWriteIntegrationTest.Extra.class
})
class RoleWriteIntegrationTest {
    @Configuration
    static class Extra {
        @Bean
        @Primary
        RoleService administrativeRoles(
                RoleRepository roles, PermissionRepository permissions, UserRepository users) {
            return new RoleService(roles, permissions, users);
        }
    }

    @Autowired
    @Qualifier("administrativeRoles")
    RoleService service;

    @Autowired RoleRepository roles;
    @Autowired PermissionRepository permissions;
    @Autowired PlatformTransactionManager manager;
    final List<Long> roleIds = new ArrayList<>();
    final List<Long> permissionIds = new ArrayList<>();
    Role original;
    Permission permission;

    @BeforeEach
    void setup() {
        permission =
                permissions.saveAndFlush(
                        new Permission(
                                "Synthetic",
                                "/synthetic/" + UUID.randomUUID(),
                                "GET",
                                "SYNTHETIC"));
        permissionIds.add(permission.getId());
        original = roles.saveAndFlush(request("Original-" + UUID.randomUUID()));
        roleIds.add(original.getId());
    }

    @AfterEach
    void clean() {
        for (Long id : roleIds) roles.deleteById(id);
        for (Long id : permissionIds) permissions.deleteById(id);
    }

    Role request(String name) {
        var role = new Role();
        role.setName(name);
        role.setActive(true);
        return role;
    }

    @Test
    void createCannotMergeAnExistingRole() {
        var injected = request("Injected");
        injected.setId(original.getId());
        assertThatIllegalArgumentException().isThrownBy(() -> service.createRole(injected));
        assertThat(roles.findById(original.getId()).orElseThrow().getName())
                .isEqualTo(original.getName());
    }

    @Test
    void roleCreationResolvesOnlyPermissionIdsAndUsesServerAuditValues() {
        var role = request("Created-" + UUID.randomUUID());
        role.setCreatedBy("FORGED");
        role.setCreatedAt(Instant.EPOCH);
        role.setUpdatedBy("FORGED");
        role.setUpdatedAt(Instant.EPOCH);
        var reference = new Permission("FORGED", "/forged", "POST", "FORGED");
        reference.setId(permission.getId());
        role.setPermissions(List.of(reference));
        var created = service.createRole(role);
        roleIds.add(created.getId());
        var persisted = roles.findById(created.getId()).orElseThrow();
        assertThat(persisted.getCreatedBy()).isNotEqualTo("FORGED");
        assertThat(persisted.getCreatedAt()).isAfter(Instant.EPOCH);
        assertThat(persisted.getUpdatedBy()).isNull();
        assertThat(persisted.getUpdatedAt()).isNull();
        assertThat(permissions.findById(permission.getId()).orElseThrow().getName())
                .isEqualTo("Synthetic");
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        tx ->
                                assertThat(
                                                roles.findById(created.getId())
                                                        .orElseThrow()
                                                        .getPermissions())
                                        .singleElement()
                                        .satisfies(
                                                p ->
                                                        assertThat(p.getId())
                                                                .isEqualTo(permission.getId())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null-row", "missing-id", "zero", "negative", "unknown", "duplicate"})
    void invalidPermissionReferencesCannotPartiallyChangeRole(String kind) {
        var patch = request("Changed");
        patch.setId(original.getId());
        var reference = new Permission();
        reference.setId(
                switch (kind) {
                    case "zero" -> 0L;
                    case "negative" -> -1L;
                    case "unknown" -> 999999999L;
                    case "missing-id" -> null;
                    default -> permission.getId();
                });
        patch.setPermissions(
                kind.equals("null-row")
                        ? Arrays.asList((Permission) null)
                        : kind.equals("duplicate")
                                ? List.of(reference, reference)
                                : List.of(reference));
        assertThatIllegalArgumentException().isThrownBy(() -> service.updateRole(patch));
        assertThat(roles.findById(original.getId()).orElseThrow().getName())
                .isEqualTo(original.getName());
    }

    @Test
    void duplicateNamesAreRejectedOnCreateAndUpdateIgnoringCase() throws Exception {
        var other = roles.saveAndFlush(request("Other-" + UUID.randomUUID()));
        roleIds.add(other.getId());
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                service.createRole(
                                        request(original.getName().toUpperCase(Locale.ROOT))));
        var patch = request(original.getName().toUpperCase(Locale.ROOT));
        patch.setId(other.getId());
        assertThatThrownBy(() -> service.updateRole(patch))
                .isInstanceOf(com.eatzy.common.exception.IdInvalidException.class);
        assertThat(roles.findById(other.getId()).orElseThrow().getName())
                .isEqualTo(other.getName());
    }

    @Test
    void validUpdateReplacesGrantsWithoutChangingPermissionMetadata() throws Exception {
        var patch = request(original.getName());
        patch.setId(original.getId());
        patch.setPermissions(List.of(permission));
        service.updateRole(patch);
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        tx ->
                                assertThat(
                                                roles.findById(original.getId())
                                                        .orElseThrow()
                                                        .getPermissions())
                                        .hasSize(1));
        assertThat(permissions.findById(permission.getId()).orElseThrow().getName())
                .isEqualTo("Synthetic");
    }
}
