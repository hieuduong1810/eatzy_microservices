package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

class OtpPayloadCipherTest {
    final OtpPayloadCipher cipher =
            new OtpPayloadCipher(java.util.Base64.getEncoder().encodeToString(new byte[32]));

    @Test
    void payloadHasRandomNonceAndIsBoundToItsDeliveryIdentity() {
        var a = cipher.encrypt("delivery-a", "123456");
        assertThat(a).isNotEqualTo(cipher.encrypt("delivery-a", "123456")).doesNotContain("123456");
        assertThat(cipher.decrypt("delivery-a", a)).isEqualTo("123456");
        assertThatThrownBy(() -> cipher.decrypt("delivery-b", a))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void malformedKeyAndTamperedCiphertextAreRejectedWithoutIncludingSecrets() {
        assertThatThrownBy(() -> new OtpPayloadCipher("bad-key"))
                .isInstanceOf(IllegalStateException.class);
        var text = cipher.encrypt("delivery", "secret-code");
        byte[] tampered = java.util.Base64.getDecoder().decode(text);
        tampered[tampered.length - 1] ^= 1;
        assertThatThrownBy(
                        () ->
                                cipher.decrypt(
                                        "delivery",
                                        java.util.Base64.getEncoder().encodeToString(tampered)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("secret-code");
    }
}
