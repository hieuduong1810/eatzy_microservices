package com.eatzy.payment.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "payment_operations", indexes = @Index(name = "idx_payment_operation_order", columnList = "order_id"))
@Getter @Setter @NoArgsConstructor
public class PaymentOperation {
    @Id @Column(length = 160)
    private String operationKey;
    @Column(nullable = false, length = 64)
    private String payloadHash;
    @Column(name = "order_id", nullable = false)
    private Long orderId;
    @Lob @Column(nullable = false, columnDefinition = "TEXT")
    private String resultJson;
    @Column(nullable = false)
    private Instant createdAt;
    @Version private Long version;
}
