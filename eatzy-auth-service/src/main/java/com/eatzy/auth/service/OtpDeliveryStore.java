package com.eatzy.auth.service;

import com.eatzy.auth.domain.*;
import com.eatzy.auth.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.time.*;
import java.util.*;

@Service
public class OtpDeliveryStore {
    public record Payload(String email, String name, String code, String baseUrl) {}

    public record Claim(String id, String owner, String encrypted, String purpose) {}

    private final OtpDeliveryRepository deliveries;
    private final EmailVerificationRepository challenges;
    private final PasswordResetRepository resets;
    private final OtpPayloadCipher cipher;
    private final ObjectMapper json;

    public OtpDeliveryStore(
            OtpDeliveryRepository deliveries,
            EmailVerificationRepository challenges,
            PasswordResetRepository resets,
            OtpPayloadCipher cipher,
            ObjectMapper json) {
        this.deliveries = deliveries;
        this.challenges = challenges;
        this.resets = resets;
        this.cipher = cipher;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(EmailVerification challenge, Payload payload) {
        enqueue(OtpDelivery.VERIFY, challenge.getId(), challenge.getExpiresAt(), payload);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(PasswordReset challenge, Payload payload) {
        enqueue(OtpDelivery.RESET, challenge.getId(), challenge.getExpiresAt(), payload);
    }

    private void enqueue(String purpose, Long challengeId, Instant expiresAt, Payload payload) {
        try {
            var job = new OtpDelivery();
            job.setId(UUID.randomUUID().toString());
            job.setPurpose(purpose);
            job.setChallengeId(challengeId);
            job.setEncryptedPayload(cipher.encrypt(job.getId(), json.writeValueAsString(payload)));
            job.setStatus("PENDING");
            job.setCreatedAt(Instant.now());
            job.setNextAttempt(Instant.now().minusMillis(1));
            job.setExpiresAt(expiresAt);
            deliveries.save(job);
        } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
            throw new IllegalStateException("Cannot queue OTP delivery");
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Claim claim() {
        Instant now = Instant.now();
        for (String id : deliveries.due(now, PageRequest.of(0, 10))) {
            String owner = UUID.randomUUID().toString();
            if (deliveries.claim(id, owner, now, now.plusSeconds(60)) != 1) continue;
            var job = deliveries.findById(id).orElseThrow();
            if (!isWanted(job)) {
                terminal(job, "CANCELED");
                continue;
            }
            return new Claim(id, owner, job.getEncryptedPayload(), job.getPurpose());
        }
        return null;
    }

    /** A code that was replaced or used, or whose account changed since, is not worth a mail. */
    private boolean isWanted(OtpDelivery job) {
        if (OtpDelivery.RESET.equals(job.getPurpose()))
            return resets.findById(job.getChallengeId())
                    .filter(reset -> !reset.isExpired())
                    .filter(reset -> PasswordService.canSignIn(reset.getUser()))
                    .isPresent();
        return challenges
                .findById(job.getChallengeId())
                .filter(challenge -> !Boolean.TRUE.equals(challenge.getIsVerified()))
                .filter(challenge -> !challenge.isExpired())
                .filter(challenge -> !challenge.getUser().isAccountBlocked())
                .filter(challenge -> !Boolean.TRUE.equals(challenge.getUser().getIsActive()))
                .isPresent();
    }

    public Payload payload(Claim claim) {
        try {
            return json.readValue(cipher.decrypt(claim.id(), claim.encrypted()), Payload.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
            throw new IllegalStateException("Invalid OTP payload");
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(Claim claim, boolean sent) {
        var job = deliveries.findById(claim.id()).orElseThrow();
        if (!claim.owner().equals(job.getLeaseOwner())) return;
        job.setAttempts(job.getAttempts() + 1);
        if (sent) terminal(job, "SENT");
        else if (job.getAttempts() >= 5 || !job.getExpiresAt().isAfter(Instant.now()))
            terminal(job, "FAILED");
        else {
            job.setNextAttempt(
                    Instant.now().plusSeconds(Math.min(60, 5L << (job.getAttempts() - 1))));
            job.setLeaseOwner(null);
            job.setLeaseUntil(null);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void cleanup() {
        Instant now = Instant.now();
        var page = PageRequest.of(0, 200);
        var expired = deliveries.expired(now, page);
        if (!expired.isEmpty()) deliveries.expire(expired, now);
        var terminal = deliveries.terminalBefore(now.minus(Duration.ofDays(7)), page);
        if (!terminal.isEmpty()) deliveries.deleteAllByIdInBatch(terminal);
    }

    private void terminal(OtpDelivery job, String status) {
        job.setStatus(status);
        job.setEncryptedPayload(null);
        job.setLeaseOwner(null);
        job.setLeaseUntil(null);
    }
}
