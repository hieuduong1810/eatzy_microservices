package com.eatzy.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;

/** Preserves legacy delivery messages that lack a durable payment intent for operator reconciliation. */
@Entity @Getter @Setter @Table(name = "payment_settlement_review")
public class SettlementReview {
    @Id private Long orderId;
    @Lob @Column(nullable = false, columnDefinition = "TEXT") private String eventJson;
    @Column(nullable = false) private Instant receivedAt = Instant.now();
    @Column(nullable = false) private String status = "REVIEW_REQUIRED";
    @Version private Long version;
}
