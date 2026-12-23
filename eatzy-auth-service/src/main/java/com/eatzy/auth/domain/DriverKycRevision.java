package com.eatzy.auth.domain;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** Private, versioned document snapshots. Operational driver state is never part of the payload. */
@Entity
@Getter
@Setter
@Table(
        name = "driver_kyc_revisions",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uk_driver_kyc_revision",
                    columnNames = {"driver_profile_id", "revision_number"}),
            @UniqueConstraint(name = "uk_driver_kyc_pending", columnNames = "pending_profile_id")
        },
        indexes =
                @Index(
                        name = "idx_driver_kyc_queue",
                        columnList = "revision_status,submitted_at,id"))
public class DriverKycRevision {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "driver_profile_id", nullable = false)
    private Long driverProfileId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "driver_profile_id", insertable = false, updatable = false)
    @org.hibernate.annotations.OnDelete(action = org.hibernate.annotations.OnDeleteAction.CASCADE)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private DriverProfile profile;

    @Column(name = "revision_number", nullable = false)
    private long revisionNumber;

    @Column(name = "base_revision_id")
    private Long baseRevisionId;

    @Column(name = "pending_profile_id")
    private Long pendingProfileId;

    @Column(name = "revision_status", nullable = false, length = 16)
    private String status;

    @Version
    @Column(name = "lock_version", nullable = false)
    private Long lockVersion;

    @Lob
    @Column(name = "documents", nullable = false, columnDefinition = "LONGTEXT")
    private String documents;

    @Column(name = "payload_schema", nullable = false)
    private int payloadSchema = 1;

    @Column(name = "submitted_by")
    private Long submittedBy;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_reason", length = 1000)
    private String reviewReason;

    @Column(name = "review_source", nullable = false, length = 24)
    private String reviewSource;
}
