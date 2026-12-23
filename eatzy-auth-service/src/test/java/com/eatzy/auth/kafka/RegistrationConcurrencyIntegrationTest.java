package com.eatzy.auth.kafka;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.auth.domain.Role;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.*;
import com.eatzy.auth.service.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.*;

@SpringJUnitConfig(RegistrationIntegrationTest.Config.class)
@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_MARIADB", matches = "true")
class RegistrationConcurrencyIntegrationTest {
    @Autowired RegistrationService registration;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired EmailVerificationRepository challenges;
    @Autowired OtpDeliveryRepository deliveries;
    @Autowired EmailService mail;
    @Autowired PlatformTransactionManager manager;

    @BeforeEach
    void setup() {
        deliveries.deleteAll();
        challenges.deleteAll();
        users.deleteAll();
        roles.deleteAll();
        reset(mail);
        var role = new Role();
        role.setName("CUSTOMER");
        role.setActive(true);
        roles.saveAndFlush(role);
    }

    @Test
    void staleEmailPrechecksCannotCreateTwoAccountsOrTwoInitialOtpDeliveries() throws Exception {
        var snapshots = new CountDownLatch(2);
        var firstGo = new CountDownLatch(1);
        var secondGo = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        String email = "registration-race@example.test";
        try {
            var first =
                    pool.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    tx -> {
                                                        assertThat(users.existsByEmail(email))
                                                                .isFalse();
                                                        snapshots.countDown();
                                                        await(firstGo);
                                                        return register(email);
                                                    }));
            var stale =
                    pool.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    tx -> {
                                                        assertThat(users.existsByEmail(email))
                                                                .isFalse();
                                                        snapshots.countDown();
                                                        await(secondGo);
                                                        return register(email);
                                                    }));
            assertThat(snapshots.await(10, TimeUnit.SECONDS)).isTrue();
            firstGo.countDown();
            first.get(15, TimeUnit.SECONDS);
            secondGo.countDown();
            assertThatThrownBy(() -> stale.get(15, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(
                            org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(users.count()).isEqualTo(1);
            assertThat(challenges.count()).isEqualTo(1);
            assertThat(deliveries.count()).isEqualTo(1);
            assertThat(users.findAll().get(0).getIsActive()).isFalse();
            verifyNoInteractions(mail);
        } finally {
            firstGo.countDown();
            secondGo.countDown();
            pool.shutdownNow();
        }
    }

    User register(String email) {
        try {
            return registration.register(input(email));
        } catch (com.eatzy.common.exception.IdInvalidException e) {
            throw new IllegalStateException(e);
        }
    }

    User input(String email) {
        return User.builder()
                .email(email)
                .name("Synthetic registration")
                .password("synthetic-controller-encoded")
                .build();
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
