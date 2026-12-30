package com.eatzy.common.security;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.*;

/** Production startup validation reports names only; it never logs credential values. */
@Component
public class ProductionConfigurationGuard implements SmartInitializingSingleton {
    private final Environment env;

    public ProductionConfigurationGuard(Environment env) {
        this.env = env;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (!env.getProperty("eatzy.production-guard", Boolean.class, false)) return;
        List<String> missing = new ArrayList<>();
        if (env.containsProperty("spring.datasource.url")) {
            require("DB_USERNAME", 1, missing);
            require("DB_PASSWORD", 12, missing);
            if (!"eatzy-system-config-service".equals(env.getProperty("spring.application.name")))
                require("EATZY_INTERNAL_TOKEN", 32, missing);
        }
        if ("eatzy-payment-service".equals(env.getProperty("spring.application.name"))) {
            if (env.getProperty("eatzy.payment.vnpay-required", Boolean.class, true)
                    || !env.getProperty("VNPAY_HASH_SECRET", "").isEmpty()
                    || !env.getProperty("VNPAY_TMN_CODE", "").isEmpty()) {
                require("VNPAY_HASH_SECRET", 32, missing);
                require("VNPAY_TMN_CODE", 1, missing);
            }
            // Bank transfers are optional, but not half set up: customers would pay with nobody hearing of it
            if (java.util.stream.Stream.of("SEPAY_ACCOUNT_NUMBER", "SEPAY_ACCOUNT_NAME", "SEPAY_BANK_CODE", "SEPAY_WEBHOOK_SECRET", "SEPAY_API_TOKEN")
                    .anyMatch(name -> !env.getProperty(name, "").isEmpty())) {
                require("SEPAY_ACCOUNT_NUMBER", 6, missing);
                require("SEPAY_ACCOUNT_NAME", 1, missing);
                require("SEPAY_BANK_CODE", 2, missing);
                require("SEPAY_WEBHOOK_SECRET", 16, missing);
            }
            String treasury = env.getProperty("PAYMENT_TREASURY_USER_ID", "");
            try {
                if (Long.parseLong(treasury) <= 0) missing.add("PAYMENT_TREASURY_USER_ID");
            } catch (NumberFormatException invalid) {
                missing.add("PAYMENT_TREASURY_USER_ID");
            }
        }
        if("eatzy-auth-service".equals(env.getProperty("spring.application.name"))) {
            require("JWT_KEYSTORE_PASSWORD",12,missing);
            if(!env.getProperty("JWT_KEYSTORE_PATH","").startsWith("file:"))missing.add("JWT_KEYSTORE_PATH (dedicated file)");
        }
        if (!missing.isEmpty())
            throw new IllegalStateException(
                    "Production configuration missing or too weak: " + String.join(", ", missing));
    }

    private void require(String name, int minimum, List<String> missing) {
        String value = env.getProperty(name, "");
        if (value.isBlank() || value.length() < minimum) missing.add(name);
    }
}
