package com.eatzy.auth.kafka;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.auth.domain.*;
import com.eatzy.auth.mapper.UserMapper;
import com.eatzy.auth.repository.*;
import com.eatzy.auth.service.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig(RegistrationIntegrationTest.Config.class)
class RegistrationIntegrationTest {
    @Autowired RegistrationService registration;
    @Autowired EmailVerificationService verification;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired EmailVerificationRepository challenges;
    @Autowired EmailService mail;
    @Autowired OtpDeliveryRepository deliveries;
    @Autowired OtpDeliveryWorker worker;
    @Autowired OtpDeliveryStore store;
    @Autowired org.springframework.transaction.PlatformTransactionManager manager;

    @BeforeEach
    void setup() {
        deliveries.deleteAll();
        challenges.deleteAll();
        users.deleteAll();
        roles.deleteAll();
        reset(mail);
        var role = new com.eatzy.auth.domain.Role();
        role.setName("CUSTOMER");
        role.setActive(true);
        roles.saveAndFlush(role);
    }

    User input() {
        return User.builder()
                .email("registration@invalid.test")
                .name("Synthetic registration")
                .password("already-encoded-in-controller")
                .build();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(
            strings = {
                "existing-id",
                "customer-profile",
                "driver-profile",
                "addresses",
                "admin-role"
            })
    void publicRegistrationCannotMergeExistingRecordsOrCreatePrivilegedRelationships(String field) {
        var victim =
                users.saveAndFlush(
                        User.builder()
                                .email("victim@example.test")
                                .name("Victim")
                                .password("synthetic")
                                .isActive(true)
                                .build());
        var request = input();
        switch (field) {
            case "existing-id" -> request.setId(victim.getId());
            case "customer-profile" -> request.setCustomerProfile(new CustomerProfile());
            case "driver-profile" -> request.setDriverProfile(new DriverProfile());
            case "addresses" -> request.setAddresses(java.util.List.of(new Address()));
            default -> {
                var role = new com.eatzy.auth.domain.Role();
                role.setName("ADMIN");
                role.setActive(true);
                request.setRole(roles.saveAndFlush(role));
            }
        }
        assertThatIllegalArgumentException().isThrownBy(() -> registration.register(request));
        assertThat(users.count()).isEqualTo(1);
        assertThat(users.findById(victim.getId()).orElseThrow().getName()).isEqualTo("Victim");
        assertThat(challenges.count()).isZero();
        assertThat(deliveries.count()).isZero();
        verifyNoInteractions(mail);
    }

    @Test
    void publicRegistrationDiscardsCallerSessionAndAuditFields() throws Exception {
        var request = input();
        request.setSessionId("FORGED_SESSION");
        request.setRefreshToken("FORGED_REFRESH");
        request.setUpdatedAt(java.time.Instant.EPOCH);
        request.setUpdatedBy("FORGED_AUDIT");
        request.setIsActive(true);
        request.setAccountBlocked(true);
        var saved = registration.register(request);
        var persisted = users.findById(saved.getId()).orElseThrow();
        assertThat(persisted.getSessionId()).isNull();
        assertThat(persisted.getRefreshToken()).isNull();
        assertThat(persisted.getUpdatedAt()).isNull();
        assertThat(persisted.getUpdatedBy()).isNull();
        assertThat(persisted.getIsActive()).isFalse();
        assertThat(persisted.isAccountBlocked()).isFalse();
        assertThat(persisted.getRole().getName()).isEqualTo("CUSTOMER");
    }

    @Test
    void aDriverStartsAsAnInactiveAccountWithTheDriverRoleOnly() throws Exception {
        assertThatIllegalStateException().isThrownBy(() -> registration.registerDriver(input()));
        assertThat(users.count()).isZero();
        var role = new com.eatzy.auth.domain.Role();
        role.setName("DRIVER");
        role.setActive(true);
        roles.saveAndFlush(role);
        var request = input();
        request.setIsActive(true);
        var saved = registration.registerDriver(request);
        var persisted = users.findById(saved.getId()).orElseThrow();
        assertThat(persisted.getRole().getName()).isEqualTo("DRIVER");
        assertThat(persisted.getIsActive()).isFalse();
        assertThat(challenges.count()).isOne();
        assertThat(deliveries.findAll().get(0).getPurpose()).isEqualTo(OtpDelivery.VERIFY);
    }

    @Test
    void aStoreOwnerStartsAsAnInactiveAccountWithTheRestaurantRoleOnly() throws Exception {
        assertThatIllegalStateException().isThrownBy(() -> registration.registerRestaurantOwner(input()));
        assertThat(users.count()).isZero();
        var role = new com.eatzy.auth.domain.Role();
        role.setName("RESTAURANT");
        role.setActive(true);
        roles.saveAndFlush(role);
        var request = input();
        request.setIsActive(true);
        var persisted = users.findById(registration.registerRestaurantOwner(request).getId()).orElseThrow();
        assertThat(persisted.getRole().getName()).isEqualTo("RESTAURANT");
        assertThat(persisted.getIsActive()).isFalse();
        assertThat(challenges.count()).isOne();
        assertThat(deliveries.findAll().get(0).getPurpose()).isEqualTo(OtpDelivery.VERIFY);
    }

    @Test
    void initialOtpIsIssuedAndOnlyVerificationActivatesAccount() throws Exception {
        var saved = registration.register(input());
        assertThat(users.findById(saved.getId()).orElseThrow().getIsActive()).isFalse();
        verifyNoInteractions(mail);
        assertThat(deliveries.findAll().get(0).getEncryptedPayload())
                .doesNotContain(saved.getEmail());
        doAnswer(
                        invocation -> {
                            assertThat(
                                            org.springframework.transaction.support
                                                    .TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            return null;
                        })
                .when(mail)
                .sendVerificationEmail(anyString(), anyString(), anyString(), anyString());
        assertThat(worker.deliverOne()).isTrue();
        var code = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(mail)
                .sendVerificationEmail(
                        eq("registration@invalid.test"), anyString(), code.capture(), anyString());
        assertThat(code.getValue()).matches("[0-9]{6}");
        assertThat(challenges.findAll().get(0).getOtpCode())
                .startsWith("$2")
                .isNotEqualTo(code.getValue());
        verification.verifyEmail(saved.getEmail(), code.getValue());
        assertThat(users.findById(saved.getId()).orElseThrow().getIsActive()).isTrue();
        assertThat(deliveries.findAll().get(0).getEncryptedPayload()).isNull();
        assertThat(deliveries.findAll().get(0).getStatus()).isEqualTo("SENT");
    }

    @Test
    void smtpFailureKeepsCommittedInactiveAccountAndQueuesBoundedRetry() throws Exception {
        doThrow(new org.springframework.mail.MailSendException("synthetic transport failure"))
                .when(mail)
                .sendVerificationEmail(anyString(), anyString(), anyString(), anyString());
        registration.register(input());
        assertThat(worker.deliverOne()).isTrue();
        assertThat(users.count()).isOne();
        assertThat(users.findAll().get(0).getIsActive()).isFalse();
        assertThat(challenges.count()).isOne();
        var job = deliveries.findAll().get(0);
        assertThat(job.getStatus()).isEqualTo("PENDING");
        assertThat(job.getAttempts()).isOne();
        assertThat(job.getNextAttempt()).isAfter(java.time.Instant.now());
        verify(mail, times(1))
                .sendVerificationEmail(anyString(), anyString(), anyString(), anyString());
        assertThat(worker.deliverOne()).isFalse();
    }

    @Test
    void callerRollbackRemovesAccountChallengeAndQueuedMail() {
        new org.springframework.transaction.support.TransactionTemplate(manager)
                .executeWithoutResult(
                        tx -> {
                            try {
                                registration.register(input());
                            } catch (Exception failure) {
                                throw new RuntimeException(failure);
                            }
                            tx.setRollbackOnly();
                        });
        assertThat(users.count()).isZero();
        assertThat(challenges.count()).isZero();
        assertThat(deliveries.count()).isZero();
        verifyNoInteractions(mail);
    }

    @Test
    void aSecondWorkerCannotClaimAnUnexpiredLeaseAndExpiredPayloadIsRemoved() throws Exception {
        registration.register(input());
        assertThat(store.claim()).isNotNull();
        assertThat(store.claim()).isNull();
        var row = deliveries.findAll().get(0);
        row.setExpiresAt(java.time.Instant.now().minusSeconds(1));
        row.setLeaseUntil(java.time.Instant.now().minusSeconds(1));
        deliveries.saveAndFlush(row);
        store.cleanup();
        assertThat(deliveries.findAll().get(0).getEncryptedPayload()).isNull();
        assertThat(worker.deliverOne()).isFalse();
        verifyNoInteractions(mail);
    }

    @Test
    void fifthFailureStopsRetriesAndErasesCiphertext() throws Exception {
        registration.register(input());
        doThrow(new org.springframework.mail.MailSendException("synthetic"))
                .when(mail)
                .sendVerificationEmail(anyString(), anyString(), anyString(), anyString());
        for (int attempt = 0; attempt < 5; attempt++) {
            var row = deliveries.findAll().get(0);
            row.setNextAttempt(java.time.Instant.now().minusSeconds(1));
            deliveries.saveAndFlush(row);
            assertThat(worker.deliverOne()).isTrue();
        }
        assertThat(deliveries.findAll().get(0).getStatus()).isEqualTo("FAILED");
        assertThat(deliveries.findAll().get(0).getEncryptedPayload()).isNull();
        assertThat(worker.deliverOne()).isFalse();
    }

    @Test
    void aStaleDueListCannotBypassARecentlyScheduledBackoff() throws Exception {
        registration.register(input());
        var row = deliveries.findAll().get(0);
        row.setNextAttempt(java.time.Instant.now().plusSeconds(30));
        deliveries.saveAndFlush(row);
        var now = java.time.Instant.now();
        Integer claimed =
                new org.springframework.transaction.support.TransactionTemplate(manager)
                        .execute(
                                tx ->
                                        deliveries.claim(
                                                row.getId(),
                                                "competing-worker",
                                                now,
                                                now.plusSeconds(60)));
        assertThat(claimed).isZero();
        verifyNoInteractions(mail);
    }

    @Configuration
    @Import({
        DurableEventsIntegrationTest.Config.class,
        RegistrationService.class,
        UserService.class,
        RoleService.class,
        EmailVerificationService.class,
        UserMapper.class,
        OtpDeliveryStore.class,
        OtpDeliveryWorker.class
    })
    static class Config {
        @Bean
        EmailService mail() {
            return mock(EmailService.class);
        }

        @Bean
        OtpPayloadCipher cipher() {
            return new OtpPayloadCipher(java.util.Base64.getEncoder().encodeToString(new byte[32]));
        }
    }
}
