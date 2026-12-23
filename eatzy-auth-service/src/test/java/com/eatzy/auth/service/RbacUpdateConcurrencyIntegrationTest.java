package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.auth.domain.Permission;
import com.eatzy.auth.domain.Role;
import com.eatzy.auth.repository.*;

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
class RbacUpdateConcurrencyIntegrationTest {
    @Autowired
    @Qualifier("administrativeRoles")
    RoleService roleService;

    @Autowired PermissionService permissionService;
    @Autowired RoleRepository roles;
    @Autowired PermissionRepository permissions;
    @Autowired PlatformTransactionManager manager;

    @ParameterizedTest
    @ValueSource(strings = {"role", "permission"})
    void concurrentStaleUpdateCannotOverwriteCommittedMetadata(String kind) throws Exception {
        String name = "Synthetic-" + UUID.randomUUID();
        Long id;
        if (kind.equals("role")) {
            var role = new Role();
            role.setName(name);
            role.setActive(true);
            id = roles.saveAndFlush(role).getId();
        } else
            id =
                    permissions
                            .saveAndFlush(new Permission(name, "/" + name, "GET", "SYNTHETIC"))
                            .getId();
        var snapshots = new CountDownLatch(2);
        var firstGo = new CountDownLatch(1);
        var secondGo = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first =
                    pool.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    tx -> {
                                                        load(kind, id);
                                                        snapshots.countDown();
                                                        await(firstGo);
                                                        update(kind, id, name, "First");
                                                        return true;
                                                    }));
            var stale =
                    pool.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    tx -> {
                                                        load(kind, id);
                                                        snapshots.countDown();
                                                        await(secondGo);
                                                        update(kind, id, name, "Stale");
                                                        return true;
                                                    }));
            assertThat(snapshots.await(10, TimeUnit.SECONDS)).isTrue();
            firstGo.countDown();
            first.get(15, TimeUnit.SECONDS);
            secondGo.countDown();
            assertThatThrownBy(() -> stale.get(15, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(
                            org.springframework.dao.OptimisticLockingFailureException.class);
            if (kind.equals("role"))
                assertThat(roles.findById(id).orElseThrow().getDescription()).isEqualTo("First");
            else assertThat(permissions.findById(id).orElseThrow().getName()).isEqualTo("First");
        } finally {
            firstGo.countDown();
            secondGo.countDown();
            pool.shutdownNow();
            if (kind.equals("role")) roles.deleteById(id);
            else permissions.deleteById(id);
        }
    }

    void load(String kind, Long id) {
        if (kind.equals("role")) roles.findById(id).orElseThrow();
        else permissions.findById(id).orElseThrow();
    }

    void update(String kind, Long id, String name, String value) {
        try {
            if (kind.equals("role")) {
                var role = new Role();
                role.setId(id);
                role.setName(name);
                role.setDescription(value);
                role.setActive(true);
                roleService.updateRole(role);
            } else {
                var permission = new Permission();
                permission.setId(id);
                permission.setName(value);
                permissionService.updatePermission(permission);
            }
        } catch (com.eatzy.common.exception.IdInvalidException e) {
            throw new IllegalStateException(e);
        }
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
