package com.eatzy.auth.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class OtpDeliveryWorker {
    private final OtpDeliveryStore store;
    private final EmailService mail;

    public OtpDeliveryWorker(OtpDeliveryStore store, EmailService mail) {
        this.store = store;
        this.mail = mail;
    }

    @Scheduled(fixedDelayString = "${eatzy.auth.otp-delivery-delay-ms:1000}")
    public void deliver() {
        for (int i = 0; i < 10; i++) {
            if (!deliverOne()) break;
        }
    }

    public boolean deliverOne() {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SMTP worker must run outside a database transaction");
        var claim = store.claim();
        if (claim == null) return false;
        boolean sent = false;
        try {
            var payload = store.payload(claim);
            if (com.eatzy.auth.domain.OtpDelivery.RESET.equals(claim.purpose()))
                mail.sendPasswordResetEmail(payload.email(), payload.name(), payload.code());
            else
                mail.sendVerificationEmail(
                        payload.email(), payload.name(), payload.code(), payload.baseUrl());
            sent = true;
        } catch (RuntimeException failure) {
            // Do not log recipient, code, decrypted payload or SMTP exception bodies.
        }
        store.complete(claim, sent);
        return true;
    }

    @Scheduled(fixedDelay = 60000)
    public void cleanup() {
        store.cleanup();
    }
}
