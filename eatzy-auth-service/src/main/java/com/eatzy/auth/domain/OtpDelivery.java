package com.eatzy.auth.domain;

import jakarta.persistence.*;

import lombok.*;

import java.time.Instant;

@Entity
@Table(
        name = "otp_deliveries",
        indexes = {
            @Index(name = "idx_otp_delivery_due", columnList = "status,next_attempt,lease_until"),
            @Index(name = "idx_otp_delivery_expiry", columnList = "status,expires_at"),
            @Index(name = "idx_otp_delivery_cleanup", columnList = "status,created_at")
        })
@Getter
@Setter
@NoArgsConstructor
public class OtpDelivery {
    public static final String VERIFY = "VERIFY";
    public static final String RESET = "RESET";

    @Id
    @Column(length = 36)
    private String id;

    @Version private long version;

    /** What the code is for, and so which table {@link #challengeId} points at. */
    @Column(nullable = false, length = 16)
    private String purpose = VERIFY;

    @Column(nullable = false)
    private Long challengeId;

    @Column(columnDefinition = "TEXT")
    private String encryptedPayload;

    @Column(nullable = false, length = 16)
    private String status;

    private String leaseOwner;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(name = "next_attempt", nullable = false)
    private Instant nextAttempt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    private int attempts;
}
