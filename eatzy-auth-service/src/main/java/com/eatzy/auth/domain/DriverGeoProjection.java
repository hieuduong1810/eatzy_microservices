package com.eatzy.auth.domain;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/** One coalesced delivery intent per driver user. Retained version fences delayed workers. */
@Entity
@Getter
@Setter
@Table(
        name = "driver_geo_projections",
        indexes =
                @Index(
                        name = "idx_driver_geo_due",
                        columnList = "published,next_attempt_at,user_id"))
public class DriverGeoProjection {
    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "projection_version", nullable = false, length = 39)
    private String projectionVersion;

    @Column(name = "online", nullable = false)
    private boolean online;

    @Column(precision = 10, scale = 8)
    private BigDecimal latitude;

    @Column(precision = 11, scale = 8)
    private BigDecimal longitude;

    @Column(name = "observed_at", nullable = false)
    private Instant observedAt;

    @Column(nullable = false)
    private boolean published;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;
}
