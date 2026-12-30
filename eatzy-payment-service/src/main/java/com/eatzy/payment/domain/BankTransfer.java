package com.eatzy.payment.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One incoming bank transfer. Kept whatever it was for, so that no customer money can disappear. */
@Entity
@Table(name = "bank_transfers", uniqueConstraints = @UniqueConstraint(name = "uk_bank_transfer_fingerprint", columnNames = "fingerprint"))
@Getter @Setter @NoArgsConstructor
public class BankTransfer {
    public enum Status {
        /** Paid the order or the top-up it names. */
        MATCHED,
        /** The order was already cancelled: the amount went to the wallet of the customer. */
        REFUNDED,
        /** Belongs to an order or a top-up, but is not what that asks for. Somebody has to decide. */
        NEEDS_REVIEW,
        /** Names nothing that Eatzy waits for. */
        UNMATCHED,
        /** Looked at by an admin: put into the wallet of the customer, or settled outside Eatzy. */
        RESOLVED
    }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 64) private String fingerprint;
    @Column(name = "provider_id", length = 64) private String providerId;
    @Column(name = "reference_code", length = 100) private String referenceCode;
    @Column(name = "account_number", nullable = false, length = 64) private String accountNumber;
    @Column(nullable = false, precision = 15, scale = 2) private BigDecimal amount;
    @Column(name = "payment_code", length = 64) private String paymentCode;
    @Column(columnDefinition = "TEXT") private String content;
    @Column(name = "transferred_at") private Instant transferredAt;
    @Column(name = "received_at", nullable = false) private Instant receivedAt;
    @Column(name = "order_id") private Long orderId;
    @Column(name = "top_up_id") private Long topUpId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 32, columnDefinition = "varchar(32)") private Status status;
    private String note;
    @Column(name = "raw_json", nullable = false, columnDefinition = "TEXT") private String rawJson;
    @Column(name = "resolved_at") private Instant resolvedAt;
    @Version private Long version;
}
