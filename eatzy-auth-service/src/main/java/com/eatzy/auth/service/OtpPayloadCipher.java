package com.eatzy.auth.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

import javax.crypto.*;
import javax.crypto.spec.*;

/**
 * OTPs are BCrypt-hashed for verification and encrypted separately for short-lived mail delivery.
 */
@Component
public class OtpPayloadCipher {
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public OtpPayloadCipher(@Value("${eatzy.auth.otp-delivery-key:}") String encoded) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException(
                    "OTP_DELIVERY_KEY must be Base64 with 32 decoded bytes");
        }
        if (bytes.length != 32)
            throw new IllegalStateException(
                    "OTP_DELIVERY_KEY must be Base64 with 32 decoded bytes");
        key = new SecretKeySpec(bytes, "AES");
    }

    public String encrypt(String id, String plain) {
        return transform(id, plain, true);
    }

    public String decrypt(String id, String encoded) {
        return transform(id, encoded, false);
    }

    private String transform(String id, String value, boolean encrypt) {
        try {
            byte[] nonce = new byte[12], input;
            if (encrypt) {
                random.nextBytes(nonce);
                input = value.getBytes(StandardCharsets.UTF_8);
            } else {
                byte[] all = Base64.getDecoder().decode(value);
                if (all.length < 28) throw new IllegalArgumentException();
                nonce = Arrays.copyOf(all, 12);
                input = Arrays.copyOfRange(all, 12, all.length);
            }
            var aes = Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(
                    encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                    key,
                    new GCMParameterSpec(128, nonce));
            aes.updateAAD(id.getBytes(StandardCharsets.UTF_8));
            byte[] result = aes.doFinal(input);
            if (!encrypt) return new String(result, StandardCharsets.UTF_8);
            byte[] all = Arrays.copyOf(nonce, nonce.length + result.length);
            System.arraycopy(result, 0, all, nonce.length, result.length);
            return Base64.getEncoder().encodeToString(all);
        } catch (Exception failure) {
            throw new IllegalStateException("OTP delivery payload cannot be processed");
        }
    }
}
