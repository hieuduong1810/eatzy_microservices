package com.eatzy.common.security;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ProductionConfigurationGuardTest {
    MockEnvironment enabled() {
        return new MockEnvironment()
                .withProperty("eatzy.production-guard", "true")
                .withProperty("spring.datasource.url", "jdbc:synthetic");
    }

    @Test
    void productionFailsBeforeServingRequestsWhenSecretsAreAbsent() {
        assertThatThrownBy(
                        () ->
                                new ProductionConfigurationGuard(enabled())
                                        .afterSingletonsInstantiated())
                .hasMessageContaining("DB_PASSWORD")
                .hasMessageContaining("EATZY_INTERNAL_TOKEN");
    }

    @Test
    void diagnosticNamesNeverRevealConfiguredCredential() {
        var e = enabled().withProperty("DB_PASSWORD", "short-demo");
        assertThatThrownBy(() -> new ProductionConfigurationGuard(e).afterSingletonsInstantiated())
                .hasMessageNotContaining("short-demo");
    }

    @Test
    void explicitProductionCredentialsPass() {
        var e =
                enabled()
                        .withProperty("DB_USERNAME", "audit")
                        .withProperty("DB_PASSWORD", "synthetic-only-password")
                        .withProperty("EATZY_INTERNAL_TOKEN", "s".repeat(32));
        assertThatCode(() -> new ProductionConfigurationGuard(e).afterSingletonsInstantiated())
                .doesNotThrowAnyException();
    }

    @Test
    void localDevelopmentIsNotForcedToUseProductionCredentials() {
        assertThatCode(
                        () ->
                                new ProductionConfigurationGuard(new MockEnvironment())
                                        .afterSingletonsInstantiated())
                .doesNotThrowAnyException();
    }

    @Test
    void paymentWithoutVnPayRequiresAnExplicitSettingAndRejectsPartialCredentials() {
        var env = enabled()
                .withProperty("spring.application.name", "eatzy-payment-service")
                .withProperty("DB_USERNAME", "audit")
                .withProperty("DB_PASSWORD", "synthetic-long-password")
                .withProperty("EATZY_INTERNAL_TOKEN", "s".repeat(32))
                .withProperty("PAYMENT_TREASURY_USER_ID", "16");
        var guard = new ProductionConfigurationGuard(env);
        assertThatThrownBy(guard::afterSingletonsInstantiated)
                .hasMessageContaining("VNPAY_HASH_SECRET", "VNPAY_TMN_CODE");
        env.withProperty("eatzy.payment.vnpay-required", "false");
        assertThatCode(guard::afterSingletonsInstantiated).doesNotThrowAnyException();
        env.withProperty("VNPAY_TMN_CODE", "sandbox");
        assertThatThrownBy(guard::afterSingletonsInstantiated).hasMessageContaining("VNPAY_HASH_SECRET");
    }

    @Test
    void bankTransfersAreOptionalButNeverHalfSetUp() {
        var env = enabled()
                .withProperty("spring.application.name", "eatzy-payment-service")
                .withProperty("DB_USERNAME", "audit")
                .withProperty("DB_PASSWORD", "synthetic-long-password")
                .withProperty("EATZY_INTERNAL_TOKEN", "s".repeat(32))
                .withProperty("PAYMENT_TREASURY_USER_ID", "16")
                .withProperty("eatzy.payment.vnpay-required", "false")
                .withProperty("SEPAY_ACCOUNT_NUMBER", "0000000000");
        var guard = new ProductionConfigurationGuard(env);
        assertThatThrownBy(guard::afterSingletonsInstantiated)
                .hasMessageContaining("SEPAY_ACCOUNT_NAME").hasMessageContaining("SEPAY_WEBHOOK_SECRET");
        env.withProperty("SEPAY_ACCOUNT_NAME", "TEST").withProperty("SEPAY_BANK_CODE", "MB")
                .withProperty("SEPAY_WEBHOOK_SECRET", "synthetic-secret-1234");
        assertThatCode(guard::afterSingletonsInstantiated).doesNotThrowAnyException();
    }
    @Test void authCannotUseBundledOrWeakProductionSigningConfiguration(){
        var env=enabled().withProperty("spring.application.name","eatzy-auth-service")
            .withProperty("DB_USERNAME","audit").withProperty("DB_PASSWORD","synthetic-long-password")
            .withProperty("EATZY_INTERNAL_TOKEN","s".repeat(32));
        assertThatThrownBy(()->new ProductionConfigurationGuard(env).afterSingletonsInstantiated()).hasMessageContaining("JWT_KEYSTORE_PASSWORD","JWT_KEYSTORE_PATH");
        env.withProperty("JWT_KEYSTORE_PASSWORD","synthetic-signing-password").withProperty("JWT_KEYSTORE_PATH","file:/run/secrets/eatzy.jks");
        assertThatCode(()->new ProductionConfigurationGuard(env).afterSingletonsInstantiated()).doesNotThrowAnyException();
    }
}
