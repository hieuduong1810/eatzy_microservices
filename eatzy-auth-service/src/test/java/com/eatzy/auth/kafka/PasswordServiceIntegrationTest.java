package com.eatzy.auth.kafka;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.eatzy.auth.domain.OtpDelivery;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.*;
import com.eatzy.auth.service.*;
import com.eatzy.common.exception.IdInvalidException;

import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.time.Instant;

@SpringJUnitConfig(PasswordServiceIntegrationTest.Config.class)
class PasswordServiceIntegrationTest {
    static final String EMAIL = "forgetful@example.test";
    static final String OLD = "old-password";
    static final String NEW = "new-password";

    @Autowired PasswordService passwords;
    @Autowired UserRepository users;
    @Autowired PasswordResetRepository resets;
    @Autowired OtpDeliveryRepository deliveries;
    @Autowired EmailVerificationRepository challenges;
    @Autowired OtpDeliveryWorker worker;
    @Autowired EmailService mail;
    @Autowired PasswordEncoder encoder;

    @BeforeEach
    void setup() {
        deliveries.deleteAll();
        resets.deleteAll();
        challenges.deleteAll();
        users.deleteAll();
        reset(mail);
        users.saveAndFlush(
                User.builder()
                        .email(EMAIL)
                        .name("Forgetful")
                        .password(encoder.encode(OLD))
                        .isActive(true)
                        .refreshToken("a-refresh-token")
                        .sessionId("a-session")
                        .build());
    }

    User account() {
        return users.findByEmail(EMAIL);
    }

    String mailedCode() {
        assertThat(worker.deliverOne()).isTrue();
        var code = ArgumentCaptor.forClass(String.class);
        verify(mail).sendPasswordResetEmail(eq(EMAIL), eq("Forgetful"), code.capture());
        verify(mail, never()).sendVerificationEmail(any(), any(), any(), any());
        return code.getValue();
    }

    static String otherThan(String code) {
        return code.equals("111111") ? "222222" : "111111";
    }

    @Test
    void aMailedCodeReplacesThePasswordOnceAndSignsTheAccountOut() throws Exception {
        passwords.sendCode(" " + EMAIL + " ");
        assertThat(deliveries.findAll().get(0).getPurpose()).isEqualTo(OtpDelivery.RESET);
        String code = mailedCode();
        assertThat(code).matches("[0-9]{6}");
        assertThat(resets.findAll().get(0).getCodeHash()).startsWith("$2").isNotEqualTo(code);

        passwords.checkCode(EMAIL, code);
        passwords.reset(EMAIL, code, NEW);

        assertThat(encoder.matches(NEW, account().getPassword())).isTrue();
        assertThat(account().getSessionId()).isNull();
        assertThat(account().getRefreshToken()).isNull();
        assertThatExceptionOfType(IdInvalidException.class)
                .isThrownBy(() -> passwords.reset(EMAIL, code, "another-password"));
        assertThat(encoder.matches(NEW, account().getPassword())).isTrue();
    }

    @Test
    void anUnknownBlockedOrUnconfirmedAccountGetsNoMailAndNoDifferentAnswer() {
        passwords.sendCode("nobody@example.test");
        var user = account();
        user.setAccountBlocked(true);
        users.saveAndFlush(user);
        passwords.sendCode(EMAIL);
        user = account();
        user.setAccountBlocked(false);
        user.setIsActive(false);
        users.saveAndFlush(user);
        passwords.sendCode(EMAIL);
        assertThat(resets.count()).isZero();
        assertThat(deliveries.count()).isZero();
        for (String email : new String[] {"nobody@example.test", EMAIL})
            assertThatExceptionOfType(IdInvalidException.class)
                    .isThrownBy(() -> passwords.checkCode(email, "123456"))
                    .withMessage("That code is not right");
    }

    @Test
    void aSecondCodeWaitsAMinuteAndThenReplacesTheFirst() throws Exception {
        passwords.sendCode(EMAIL);
        String first = mailedCode();
        passwords.sendCode(EMAIL);
        assertThat(deliveries.count()).isOne();

        var open = resets.findAll().get(0);
        open.setCreatedAt(Instant.now().minusSeconds(61));
        resets.saveAndFlush(open);
        reset(mail);
        passwords.sendCode(EMAIL);
        String second = mailedCode();
        assertThat(resets.count()).isOne();
        if (!first.equals(second))
            assertThatExceptionOfType(IdInvalidException.class)
                    .isThrownBy(() -> passwords.checkCode(EMAIL, first));
        passwords.checkCode(EMAIL, second);
    }

    @Test
    void fiveWrongCodesEndTheCodeEvenForTheRightOne() throws Exception {
        passwords.sendCode(EMAIL);
        String code = mailedCode();
        for (int i = 0; i < 5; i++)
            assertThatExceptionOfType(IdInvalidException.class)
                    .isThrownBy(() -> passwords.checkCode(EMAIL, otherThan(code)))
                    .withMessage("That code is not right");
        assertThatExceptionOfType(IdInvalidException.class)
                .isThrownBy(() -> passwords.reset(EMAIL, code, NEW))
                .withMessageContaining("no longer valid");
        assertThat(encoder.matches(OLD, account().getPassword())).isTrue();
        assertThat(account().getSessionId()).isEqualTo("a-session");
    }

    @Test
    void anExpiredCodeIsRefusedAndItsMailIsNotSentAnyMore() {
        passwords.sendCode(EMAIL);
        var open = resets.findAll().get(0);
        open.setExpiresAt(Instant.now().minusSeconds(1));
        resets.saveAndFlush(open);
        assertThatExceptionOfType(IdInvalidException.class)
                .isThrownBy(() -> passwords.checkCode(EMAIL, "123456"))
                .withMessageContaining("no longer valid");
        assertThat(worker.deliverOne()).isFalse();
        assertThat(deliveries.findAll().get(0).getStatus()).isEqualTo("CANCELED");
        verifyNoInteractions(mail);
    }

    @Test
    void changingTakesTheCurrentPasswordAndKeepsTheSession() throws Exception {
        assertThatExceptionOfType(IdInvalidException.class)
                .isThrownBy(() -> passwords.change(EMAIL, "not-it", NEW))
                .withMessage("Your current password is not right");
        assertThatExceptionOfType(IdInvalidException.class)
                .isThrownBy(() -> passwords.change(EMAIL, OLD, OLD))
                .withMessageContaining("different");
        assertThat(encoder.matches(OLD, account().getPassword())).isTrue();

        passwords.change(EMAIL, OLD, NEW);
        assertThat(encoder.matches(NEW, account().getPassword())).isTrue();
        assertThat(account().getSessionId()).isEqualTo("a-session");
    }

    @Test
    void tooShortAndTooLongPasswordsAreRefusedBeforeTheCodeIsLookedAt() {
        passwords.sendCode(EMAIL);
        for (String bad : new String[] {null, "seven77", "x".repeat(73), "ệ".repeat(30)})
            assertThatExceptionOfType(IdInvalidException.class)
                    .isThrownBy(() -> passwords.reset(EMAIL, "123456", bad))
                    .withMessageMatching(".*(at least 8|too long).*");
        assertThat(resets.findAll().get(0).getFailedAttempts()).isZero();
    }

    @Configuration
    @Import({
        DurableEventsIntegrationTest.Config.class,
        PasswordService.class,
        OtpDeliveryStore.class,
        OtpDeliveryWorker.class
    })
    static class Config {
        @Bean
        EmailService mail() {
            return mock(EmailService.class);
        }

        @Bean
        PasswordEncoder passwordEncoder() {
            return new BCryptPasswordEncoder(4);
        }

        @Bean
        OtpPayloadCipher cipher() {
            return new OtpPayloadCipher(java.util.Base64.getEncoder().encodeToString(new byte[32]));
        }
    }
}
