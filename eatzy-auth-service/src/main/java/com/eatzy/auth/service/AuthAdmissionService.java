package com.eatzy.auth.service;

import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Shared fixed windows anchored to the first admitted request, using Redis TTL rather than JVM
 * clocks.
 */
@Service
public final class AuthAdmissionService {
    public enum Action {
        LOGIN(60, 300, 10),
        REGISTER(3600, 60, 3),
        VERIFY(900, 300, 10),
        RESEND(3600, 60, 3),
        CHECK(60, 600, 30),
        REFRESH(60, 600, 0),
        FORGOT(3600, 60, 5),
        RESET(900, 300, 20),
        CHANGE(900, 300, 10),
        UPLOAD(3600, 2000, 100);
        final long seconds;
        final int globalLimit;
        final int identityLimit;

        Action(long seconds, int globalLimit, int identityLimit) {
            this.seconds = seconds;
            this.globalLimit = globalLimit;
            this.identityLimit = identityLimit;
        }
    }

    private static final DefaultRedisScript<Long> ADMIT =
            new DefaultRedisScript<>(
                    """
        local current = tonumber(redis.call('GET', KEYS[1]) or '0')
        local ttl = redis.call('PTTL', KEYS[1])
        if current >= tonumber(ARGV[1]) then
            if ttl < 0 then redis.call('PEXPIRE', KEYS[1], ARGV[2]); ttl=tonumber(ARGV[2]) end
            return math.max(ttl, 1)
        end
        redis.call('INCR', KEYS[1])
        if current == 0 or ttl < 0 then redis.call('PEXPIRE', KEYS[1], ARGV[2]) end
        return 0
        """,
                    Long.class);
    private final StringRedisTemplate redis;
    private final Environment environment;
    private final byte[] fingerprintKey;

    public AuthAdmissionService(StringRedisTemplate redis, Environment environment) {
        this.redis = redis;
        this.environment = environment;
        try {
            byte[] rootKey =
                    Base64.getDecoder()
                            .decode(environment.getRequiredProperty("eatzy.auth.otp-delivery-key"));
            if (rootKey.length != 32) throw new IllegalArgumentException();
            Mac derivation = Mac.getInstance("HmacSHA256");
            derivation.init(new SecretKeySpec(rootKey, "HmacSHA256"));
            fingerprintKey =
                    derivation.doFinal(
                            "eatzy-auth-admission-key-v1".getBytes(StandardCharsets.UTF_8));
            java.util.Arrays.fill(rootKey, (byte) 0);
        } catch (RuntimeException | java.security.GeneralSecurityException ex) {
            throw new IllegalStateException(
                    "A 32-byte OTP delivery key is required for auth admission");
        }
        for (Action action : Action.values()) {
            limit(action, "global", action.globalLimit);
            if (action.identityLimit > 0) limit(action, "identity", action.identityLimit);
        }
    }

    public void requireGlobal(Action action) {
        consume(action, "global", limit(action, "global", action.globalLimit));
    }

    public void requireIdentity(Action action, String identifier) {
        if (action.identityLimit == 0) return;
        String normalized = identifier == null ? "" : identifier.trim().toLowerCase(Locale.ROOT);
        // Validation still owns the public DTO error; malformed identities cannot create unbounded
        // Redis keys.
        if (normalized.isEmpty() || normalized.length() > 512)
            throw new AuthAdmissionException(429, 60);
        consume(
                action,
                "identity:" + fingerprint(action, normalized),
                limit(action, "identity", action.identityLimit));
    }

    private void consume(Action action, String scope, int maximum) {
        Long retry;
        try {
            retry =
                    redis.execute(
                            ADMIT,
                            List.of("{eatzy-auth-admission}:" + action.name() + ":" + scope),
                            Integer.toString(maximum),
                            Long.toString(action.seconds * 1000));
        } catch (RuntimeException ex) {
            throw new AuthAdmissionException(503, 5);
        }
        if (retry == null || retry < 0) throw new AuthAdmissionException(503, 5);
        if (retry > 0) throw new AuthAdmissionException(429, Math.max(1, (retry + 999) / 1000));
    }

    private int limit(Action action, String scope, int fallback) {
        int value =
                environment.getProperty(
                        "eatzy.auth.abuse."
                                + action.name().toLowerCase(Locale.ROOT)
                                + "-"
                                + scope
                                + "-limit",
                        Integer.class,
                        fallback);
        if (value < 1 || value > 100000)
            throw new IllegalStateException("Auth admission limits must be between 1 and 100000");
        return value;
    }

    private String fingerprint(Action action, String identifier) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(fingerprintKey, "HmacSHA256"));
            return HexFormat.of()
                    .formatHex(
                            mac.doFinal(
                                    ("eatzy-auth-admission-v1\0"
                                                    + action.name()
                                                    + "\0"
                                                    + identifier)
                                            .getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 is required");
        }
    }
}
