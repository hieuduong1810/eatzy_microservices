package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.*;
import java.util.concurrent.*;

@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_REDIS", matches = "true")
class AuthAdmissionRedisIntegrationTest {
    LettuceConnectionFactory connection;
    StringRedisTemplate redis;
    final String globalKey = "{eatzy-auth-admission}:LOGIN:global";

    @BeforeEach
    void setup() {
        connection = new LettuceConnectionFactory("127.0.0.1", 16379);
        connection.afterPropertiesSet();
        connection.start();
        redis = new StringRedisTemplate(connection);
        redis.afterPropertiesSet();
        redis.delete(globalKey);
    }

    @AfterEach
    void close() {
        redis.delete(globalKey);
        connection.destroy();
    }

    @Test
    void concurrentReplicasShareExactlyTenIdentityAdmissions() throws Exception {
        var first = new AuthAdmissionService(redis, AuthAdmissionServiceTest.environment());
        var second = new AuthAdmissionService(redis, AuthAdmissionServiceTest.environment());
        String email = UUID.randomUUID() + "@example.test";
        var executor = Executors.newFixedThreadPool(6);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                final int index = i;
                tasks.add(
                        () -> {
                            try {
                                (index % 2 == 0 ? first : second)
                                        .requireIdentity(
                                                AuthAdmissionService.Action.LOGIN,
                                                index % 2 == 0
                                                        ? email
                                                        : email.toUpperCase(Locale.ROOT));
                                return true;
                            } catch (AuthAdmissionException ex) {
                                assertThat(ex.status()).isEqualTo(429);
                                return false;
                            }
                        });
            }
            int accepted = 0;
            for (var result : executor.invokeAll(tasks)) if (result.get()) accepted++;
            assertThat(accepted).isEqualTo(10);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void globalLimitIsSharedAndCannotBeBypassedByChangingIdentity() {
        var env =
                AuthAdmissionServiceTest.environment()
                        .withProperty("eatzy.auth.abuse.login-global-limit", "2");
        var first = new AuthAdmissionService(redis, env);
        var second = new AuthAdmissionService(redis, env);
        first.requireGlobal(AuthAdmissionService.Action.LOGIN);
        second.requireGlobal(AuthAdmissionService.Action.LOGIN);
        assertThatThrownBy(() -> first.requireGlobal(AuthAdmissionService.Action.LOGIN))
                .isInstanceOf(AuthAdmissionException.class);
        assertThat(redis.opsForValue().get(globalKey)).isEqualTo("2");
        assertThat(redis.getExpire(globalKey, TimeUnit.SECONDS)).isBetween(1L, 60L);
    }

    @Test
    void expiredWindowReopensAndRejectedRequestsDoNotExtendIt() throws Exception {
        var service =
                new AuthAdmissionService(
                        redis,
                        AuthAdmissionServiceTest.environment()
                                .withProperty("eatzy.auth.abuse.login-global-limit", "1"));
        service.requireGlobal(AuthAdmissionService.Action.LOGIN);
        redis.expire(globalKey, 5000, TimeUnit.MILLISECONDS);
        assertThatThrownBy(() -> service.requireGlobal(AuthAdmissionService.Action.LOGIN))
                .isInstanceOf(AuthAdmissionException.class);
        assertThat(redis.getExpire(globalKey, TimeUnit.MILLISECONDS)).isBetween(1L, 5000L);
        redis.expire(globalKey, 1, TimeUnit.MILLISECONDS);
        Thread.sleep(50);
        service.requireGlobal(AuthAdmissionService.Action.LOGIN);
        assertThat(redis.opsForValue().get(globalKey)).isEqualTo("1");
    }
}
