package com.eatzy.common.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.core.env.Environment;

/** Dedicated read-only scraping credential; never a user or an internal business-service token. */
public final class MetricsCredentials {
    public static final String HEADER = "X-Eatzy-Metrics-Token";
    private MetricsCredentials() {}

    public static boolean matches(Environment environment, List<String> supplied) {
        String expected = environment.getProperty("EATZY_METRICS_TOKEN", "");
        if (expected.length() < 32 || expected.length() > 512 || supplied == null || supplied.size() != 1) return false;
        String value = supplied.get(0);
        return value != null && value.length() >= 32 && value.length() <= 512
                && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), value.getBytes(StandardCharsets.UTF_8));
    }
}
