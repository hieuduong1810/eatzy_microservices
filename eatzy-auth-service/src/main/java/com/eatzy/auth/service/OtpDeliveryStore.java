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

    public record Claim(String id, String owner, String encrypted) {}

    private final OtpDeliveryRepository deliveries;
    private final EmailVerificationRepository challenges;
    private final OtpPayloadCipher cipher;
    private final ObjectMapper json;

    public OtpDeliveryStore(
            OtpDeliveryRepository deliveries,
            EmailVerificationRepository challenges,
            OtpPayloadCipher cipher,
            ObjectMapper json) {
        this.deliveries = deliveries;
        this.challenges = challenges;
        this.cipher = cipher;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(EmailVerification challenge, Payload payload) {
        try {
            var job = new OtpDelivery();
            job.setId(UUID.randomUUID().toString());
            job.setChallengeId(challenge.getId());
            job.setEncryptedPayload(cipher.encrypt(job.getId(), json.writeValueAsString(payload)));
            job.setStatus("PENDING");
            job.setCreatedAt(Instant.now());
            job.setNextAttempt(Instant.now().minusMillis(1));
            job.setExpiresAt(challenge.getExpiresAt());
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
            var challenge = challenges.findById(job.getChallengeId()).orElse(null);
            if (challenge == null
                    || Boolean.TRUE.equals(challenge.getIsVerified())
                    || challenge.isExpired()
                    || challenge.getUser().isAccountBlocked()
                    || Boolean.TRUE.equals(challenge.getUser().getIsActive())) {
                terminal(job, "CANCELED");
                continue;
            }
            return new Claim(id, owner, job.getEncryptedPayload());
        }
        return null;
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
