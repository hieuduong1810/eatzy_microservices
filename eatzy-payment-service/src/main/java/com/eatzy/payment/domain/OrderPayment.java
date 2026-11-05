package com.eatzy.payment.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Per-order financial state and cancellation tombstone, serialized by a database row lock. */
@Entity
@Table(name = "order_payments", uniqueConstraints = @UniqueConstraint(name = "uk_order_payment_provider_ref", columnNames = "provider_reference"))
@Getter @Setter @NoArgsConstructor
public class OrderPayment {
    @Id private Long orderId;
    private Long customerId;
    private Long driverId;
    private String method;
    @Column(nullable = false) private String status;
    @Column(precision = 15, scale = 2) private BigDecimal amount;
    private boolean cancelled;
    private boolean settled;
    @Column(name = "provider_reference", length = 100) private String providerReference;
    @Column(length = 100, unique = true) private String providerTransaction;
    @Column(columnDefinition = "TEXT") private String paymentUrl;
    private Instant createdAt;
    private Instant expiresAt;
    @Version private Long version;
}
