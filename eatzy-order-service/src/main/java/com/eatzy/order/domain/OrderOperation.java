package com.eatzy.order.domain;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Durable saga command. A lease may be retried; every participant must deduplicate its operation
 * key.
 */
@Entity
@Getter
@Setter
@Table(
        name = "order_operations",
        indexes = @Index(name = "idx_order_operation_due", columnList = "state,nextAttemptAt"))
public class OrderOperation {
    @Id
    @Column(length = 160)
    private String id;

    @Column(nullable = false)
    private Long orderId;

    @Column(nullable = false, length = 32)
    private String action;

    @Column(nullable = false, length = 32)
    private String state = "READY";

    @Lob
    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String payload;

    private Instant nextAttemptAt = Instant.EPOCH;
    private int attempts;

    @Column(length = 200)
    private String lastError;

    @Version private Long version;
}
