package com.eatzy.auth.service;

import com.eatzy.auth.domain.User;
import com.eatzy.auth.mapper.UserMapper;
import com.eatzy.auth.repository.UserRepository;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** No test-managed transaction: assertions observe committed database session state. */
@SpringJUnitConfig(RefreshTokenIntegrationTest.TestConfiguration.class)
class RefreshTokenIntegrationTest {
    @Autowired UserRepository users;
    @Autowired com.eatzy.auth.repository.AddressRepository addressRows;
    @Autowired UserService service;
    @Autowired PlatformTransactionManager transactionManager;

    private User user;

    @BeforeEach
    void setUp() {
        addressRows.deleteAll();
        users.deleteAll();
        user = users.saveAndFlush(User.builder().email("audit@example.test").password("test-only")
                .name("Original").isActive(true).refreshToken("old-token").build());
    }

    @Test
    void consumedTokenCannotRotateAgain() {
        assertThat(service.rotateRefreshToken(user.getId(), "old-token", "new-token")).isTrue();
        assertThat(service.rotateRefreshToken(user.getId(), "old-token", "replayed-token")).isFalse();
        assertToken("new-token");
    }

    @Test
    void concurrentRefreshRequestsAcceptExactlyOneReplacement() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch snapshots = new CountDownLatch(2);
        CountDownLatch execute = new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                String replacement = "replacement-" + i;
                futures.add(executor.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                    assertThat(users.findById(user.getId()).orElseThrow().getRefreshToken()).isEqualTo("old-token");
                    snapshots.countDown();
                    await(execute);
                    return service.rotateRefreshToken(user.getId(), "old-token", replacement);
                })));
            }
            assertThat(snapshots.await(10, TimeUnit.SECONDS)).isTrue();
            execute.countDown();
            assertThat(List.of(futures.get(0).get(20, TimeUnit.SECONDS), futures.get(1).get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(users.findById(user.getId()).orElseThrow().getRefreshToken())
                    .isIn("replacement-0", "replacement-1");
        } finally {
            execute.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void logoutAfterRefreshReadPreventsSessionResurrection() throws Exception {
        assertRevocationWins(() -> assertThat(service.updateUserToken(null, user.getEmail())).isTrue(), null);
    }

    @Test
    void newLoginAfterRefreshReadInvalidatesTheOldSession() throws Exception {
        assertRevocationWins(() -> assertThat(service.updateUserToken("login-token", user.getEmail())).isTrue(),
                "login-token");
    }

    @Test
    void deactivationAfterRefreshReadPreventsRotation() throws Exception {
        assertRevocationWins(() -> service.setUserActiveStatus(user.getId(), false), null);
        assertThat(users.findById(user.getId()).orElseThrow().getIsActive()).isFalse();
    }

    @Test
    void inactiveAccountCannotAcquireLoginOrRefreshToken() {
        service.setUserActiveStatus(user.getId(), false);
        assertThat(service.rotateRefreshToken(user.getId(), "old-token", "new-token")).isFalse();
        assertThat(service.updateUserToken("login-token", user.getEmail())).isFalse();
        assertToken(null);
    }

    @Test
    void staleProfileUpdateCannotRestoreAConsumedRefreshToken() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch snapshot = new CountDownLatch(1);
        CountDownLatch update = new CountDownLatch(1);
        try {
            Future<?> profile = executor.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                User loaded = users.findById(user.getId()).orElseThrow();
                assertThat(loaded.getRefreshToken()).isEqualTo("old-token");
                snapshot.countDown();
                await(update);
                loaded.setName("Updated profile");
                users.save(loaded);
                return null;
            }));
            assertThat(snapshot.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(service.rotateRefreshToken(user.getId(), "old-token", "new-token")).isTrue();
            update.countDown();
            profile.get(20, TimeUnit.SECONDS);
            assertToken("new-token");
            assertThat(users.findById(user.getId()).orElseThrow().getName()).isEqualTo("Updated profile");
        } finally {
            update.countDown();
            executor.shutdownNow();
        }
    }

    private void assertRevocationWins(Runnable revoke, String expectedToken) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch snapshot = new CountDownLatch(1);
        CountDownLatch rotate = new CountDownLatch(1);
        try {
            Future<Boolean> refresh = executor.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                assertThat(users.findById(user.getId()).orElseThrow().getRefreshToken()).isEqualTo("old-token");
                snapshot.countDown();
                await(rotate);
                return service.rotateRefreshToken(user.getId(), "old-token", "refresh-after-revocation");
            }));
            assertThat(snapshot.await(10, TimeUnit.SECONDS)).isTrue();
            revoke.run();
            rotate.countDown();
            assertThat(refresh.get(20, TimeUnit.SECONDS)).isFalse();
            assertToken(expectedToken);
        } finally {
            rotate.countDown();
            executor.shutdownNow();
        }
    }

    private void assertToken(String expected) {
        assertThat(users.findById(user.getId()).orElseThrow().getRefreshToken()).isEqualTo(expected);
    }

    private void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(error);
        }
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableJpaRepositories(basePackageClasses = UserRepository.class)
    @Import(UserService.class)
    static class TestConfiguration {
        @Bean
        DataSource dataSource() {
            if ("true".equalsIgnoreCase(System.getenv("EATZY_AUDIT_MARIADB"))) {
                return new DriverManagerDataSource("jdbc:mariadb://127.0.0.1:13317/eatzy_audit",
                        "audit", "audit-local-only");
            }
            return new DriverManagerDataSource(
                    "jdbc:h2:mem:auth-audit-" + java.util.UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000;MODE=MariaDB", "sa", "");
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(dataSource);
            factory.setPackagesToScan(User.class.getPackageName());
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
            return factory;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
            return new JpaTransactionManager(entityManagerFactory);
        }

        @Bean RoleService roleService() { return mock(RoleService.class); }
        @Bean UserMapper userMapper() { return new UserMapper(); }
    }
}
