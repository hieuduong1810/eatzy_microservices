package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.auth.domain.Permission;
import com.eatzy.auth.domain.Role;
import com.eatzy.auth.repository.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.*;

@SpringJUnitConfig({
    RefreshTokenIntegrationTest.TestConfiguration.class,
    RoleWriteIntegrationTest.Extra.class,
    PermissionWriteIntegrationTest.Extra.class
})
@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_MARIADB", matches = "true")
class RbacCreationConcurrencyIntegrationTest {
    @Autowired
    @Qualifier("administrativeRoles")
    RoleService roleService;

    @Autowired PermissionService permissionService;
    @Autowired RoleRepository roles;
    @Autowired PermissionRepository permissions;
    @Autowired PlatformTransactionManager manager;

    @ParameterizedTest
    @ValueSource(strings = {"role", "permission"})
    void staleDuplicatePrecheckCannotCommitTwoRecords(String kind) throws Exception {
        String identity = "Synthetic-" + UUID.randomUUID();
        var snapshots = new CountDownLatch(2);
        var firstGo = new CountDownLatch(1);
        var secondGo = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        Long created = null;
        try {
            var first =
                    pool.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    tx -> {
                                                        precheck(kind, identity);
                                                        snapshots.countDown();
                                                        await(firstGo);
                                                        return create(kind, identity);
                                                    }));
            var stale =
                    pool.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    tx -> {
                                                        precheck(kind, identity);
                                                        snapshots.countDown();
                                                        await(secondGo);
                                                        return create(kind, identity);
                                                    }));
            assertThat(snapshots.await(10, TimeUnit.SECONDS)).isTrue();
            firstGo.countDown();
            created = first.get(15, TimeUnit.SECONDS);
            secondGo.countDown();
            assertThatThrownBy(() -> stale.get(15, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(
                            org.springframework.dao.DataIntegrityViolationException.class);
        } finally {
            firstGo.countDown();
            secondGo.countDown();
            pool.shutdownNow();
            if (created != null) {
                if (kind.equals("role")) roles.deleteById(created);
                else permissions.deleteById(created);
            }
        }
    }

    void precheck(String kind, String identity) {
        if (kind.equals("role")) assertThat(roles.existsByNameIgnoreCase(identity)).isFalse();
        else
            assertThat(
                            permissions.existsByApiPathAndMethodAndModule(
                                    "/" + identity, "GET", "SYNTHETIC"))
                    .isFalse();
    }

    Long create(String kind, String identity) {
        if (kind.equals("role")) {
            var role = new Role();
            role.setName(identity);
            role.setActive(true);
            return roleService.createRole(role).getId();
        }
        return permissionService
                .createPermission(new Permission("Synthetic", "/" + identity, "GET", "SYNTHETIC"))
                .getId();
    }

    void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS))
                throw new IllegalStateException("Fixture barrier timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
