package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.auth.domain.*;
import com.eatzy.auth.domain.Role;
import com.eatzy.auth.repository.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;

@SpringJUnitConfig({
    RefreshTokenIntegrationTest.TestConfiguration.class,
    PermissionWriteIntegrationTest.Extra.class
})
class PermissionWriteIntegrationTest {
    @Configuration
    @Import(PermissionService.class)
    static class Extra {}

    @Autowired PermissionService service;
    @Autowired PermissionRepository permissions;
    @Autowired RoleRepository roles;
    @Autowired PlatformTransactionManager manager;
    final List<Long> roleIds = new ArrayList<>();
    final List<Long> permissionIds = new ArrayList<>();
    Permission original;

    @BeforeEach
    void setup() {
        original = seed("Original", "/synthetic/" + UUID.randomUUID());
    }

    @AfterEach
    void clean() {
        for (Long id : roleIds) roles.deleteById(id);
        for (Long id : permissionIds) permissions.deleteById(id);
    }

    Permission seed(String name, String path) {
        var p = permissions.saveAndFlush(new Permission(name, path, "GET", "SYNTHETIC"));
        permissionIds.add(p.getId());
        return p;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(longs = {0, 1, 999999999})
    void createWithAnySuppliedIdCannotMergeAnExistingPermission(long id) {
        var request =
                new Permission("Injected", original.getApiPath() + "/new", "POST", "SYNTHETIC");
        request.setId(id == 1 ? original.getId() : id);
        assertThatIllegalArgumentException().isThrownBy(() -> service.createPermission(request));
        assertThat(permissions.findById(original.getId()).orElseThrow().getName())
                .isEqualTo("Original");
    }

    @Test
    void createUsesOnlyAllowedFieldsAndServerAuditValues() {
        var request =
                new Permission("Created", original.getApiPath() + "/new", "POST", "SYNTHETIC");
        request.setCreatedAt(Instant.EPOCH);
        request.setCreatedBy("FORGED");
        request.setUpdatedAt(Instant.EPOCH);
        request.setUpdatedBy("FORGED");
        var created = service.createPermission(request);
        permissionIds.add(created.getId());
        var persisted = permissions.findById(created.getId()).orElseThrow();
        assertThat(persisted.getCreatedAt()).isAfter(Instant.EPOCH);
        assertThat(persisted.getCreatedBy()).isNotEqualTo("FORGED");
        assertThat(persisted.getUpdatedAt()).isNull();
        assertThat(persisted.getUpdatedBy()).isNull();
    }

    @Test
    void duplicateUpdateLeavesTheOriginalRecordUnchanged() {
        var other = seed("Other", original.getApiPath() + "/other");
        var patch =
                new Permission("Changed", other.getApiPath(), other.getMethod(), other.getModule());
        patch.setId(original.getId());
        assertThatThrownBy(() -> service.updatePermission(patch))
                .isInstanceOf(com.eatzy.common.exception.IdInvalidException.class);
        var persisted = permissions.findById(original.getId()).orElseThrow();
        assertThat(persisted.getName()).isEqualTo("Original");
        assertThat(persisted.getApiPath()).isEqualTo(original.getApiPath());
    }

    @Test
    void sparseUpdateExcludesTheCurrentRecordFromDuplicateDetection() throws Exception {
        var patch = new Permission();
        patch.setId(original.getId());
        patch.setName("Renamed");
        patch.setCreatedBy("FORGED");
        var changed = service.updatePermission(patch);
        assertThat(changed.getApiPath()).isEqualTo(original.getApiPath());
        assertThat(permissions.findById(original.getId()).orElseThrow().getName())
                .isEqualTo("Renamed");
        assertThat(permissions.findById(original.getId()).orElseThrow().getCreatedBy())
                .isNotEqualTo("FORGED");
    }

    @Test
    void duplicateCreateCannotInsertAnotherTuple() {
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                service.createPermission(
                                        new Permission(
                                                "Duplicate",
                                                original.getApiPath(),
                                                original.getMethod(),
                                                original.getModule())));
    }

    @Test
    void deletingLinkedPermissionUpdatesRoleLinksInsideTheSameTransaction() {
        var role = new Role();
        role.setName("Synthetic-" + UUID.randomUUID());
        role.setActive(true);
        role.setPermissions(new ArrayList<>(List.of(original)));
        role = roles.saveAndFlush(role);
        roleIds.add(role.getId());
        Long roleId = role.getId();
        service.deletePermission(original.getId());
        assertThat(permissions.findById(original.getId())).isEmpty();
        permissionIds.remove(original.getId());
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        tx ->
                                assertThat(roles.findById(roleId).orElseThrow().getPermissions())
                                        .isEmpty());
    }
}
