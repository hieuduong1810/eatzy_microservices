package com.eatzy.auth.config;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.security.*;
import java.security.interfaces.*;

class SigningKeyIdentityTest {
    KeyPair pair(int bits) throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(bits);
        return generator.generateKeyPair();
    }

    @Test
    void restartKeepsKidAndTrueRotationChangesIt() throws Exception {
        var first = pair(2048);
        var second = pair(2048);
        var a =
                SecurityConfiguration.signingKey(
                        (RSAPublicKey) first.getPublic(), (RSAPrivateKey) first.getPrivate());
        var restart =
                SecurityConfiguration.signingKey(
                        (RSAPublicKey) first.getPublic(), (RSAPrivateKey) first.getPrivate());
        var rotated =
                SecurityConfiguration.signingKey(
                        (RSAPublicKey) second.getPublic(), (RSAPrivateKey) second.getPrivate());
        assertThat(a.getKeyID()).isEqualTo(restart.getKeyID()).isNotEqualTo(rotated.getKeyID());
    }

    @Test
    void weakRsaCannotSignTokens() throws Exception {
        var weak = pair(1024);
        assertThatThrownBy(
                        () ->
                                SecurityConfiguration.signingKey(
                                        (RSAPublicKey) weak.getPublic(),
                                        (RSAPrivateKey) weak.getPrivate()))
                .isInstanceOf(IllegalStateException.class);
    }
}
