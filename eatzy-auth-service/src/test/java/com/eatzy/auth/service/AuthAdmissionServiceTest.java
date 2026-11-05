package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.env.MockEnvironment;

import java.util.*;

class AuthAdmissionServiceTest {
    static MockEnvironment environment() {
        return new MockEnvironment()
                .withProperty(
                        "eatzy.auth.otp-delivery-key",
                        Base64.getEncoder().encodeToString(new byte[32]));
    }

    @Test
    void emailKeysAreKeyedFingerprintsAndCanonicalAcrossInstances() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(0L);
        var first = new AuthAdmissionService(redis, environment());
        var second = new AuthAdmissionService(redis, environment());
        first.requireIdentity(AuthAdmissionService.Action.LOGIN, " User@Example.test ");
        second.requireIdentity(AuthAdmissionService.Action.LOGIN, "user@example.test");
        var keys = ArgumentCaptor.forClass(List.class);
        verify(redis, times(2))
                .execute(any(RedisScript.class), keys.capture(), any(Object[].class));
        assertThat(keys.getAllValues().get(0)).isEqualTo(keys.getAllValues().get(1));
        assertThat(keys.getValue().toString())
                .doesNotContain("User", "user@", "Example", "example.test");
    }

    @Test
    void redisOutageNullAndNegativeResultFailClosedWithoutLeakingDetails() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenThrow(new IllegalStateException("redis://secret-host/password"))
                .thenReturn(null)
                .thenReturn(-1L);
        var service = new AuthAdmissionService(redis, environment());
        for (int i = 0; i < 3; i++)
            assertThatThrownBy(() -> service.requireGlobal(AuthAdmissionService.Action.LOGIN))
                    .isInstanceOfSatisfying(
                            AuthAdmissionException.class,
                            ex -> {
                                assertThat(ex.status()).isEqualTo(503);
                                assertThat(ex.retryAfterSeconds()).isEqualTo(5);
                                assertThat(ex.getMessage()).doesNotContain("secret", "password");
                            });
    }

    @Test
    void deniedWindowReportsCeilingRetrySeconds() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(1001L);
        assertThatThrownBy(
                        () ->
                                new AuthAdmissionService(redis, environment())
                                        .requireGlobal(AuthAdmissionService.Action.LOGIN))
                .isInstanceOfSatisfying(
                        AuthAdmissionException.class,
                        ex -> {
                            assertThat(ex.status()).isEqualTo(429);
                            assertThat(ex.retryAfterSeconds()).isEqualTo(2);
                        });
    }

    @Test
    void invalidLimitsAreRejectedAtStartup() {
        assertThatThrownBy(
                        () ->
                                new AuthAdmissionService(
                                        mock(StringRedisTemplate.class),
                                        environment()
                                                .withProperty(
                                                        "eatzy.auth.abuse.login-global-limit",
                                                        "0")))
                .isInstanceOf(IllegalStateException.class);
    }
}
