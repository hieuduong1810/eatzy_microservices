package com.eatzy.payment.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Money that somebody wants to put into the own wallet by bank transfer. */
@Entity
@Table(name = "wallet_top_ups", uniqueConstraints = @UniqueConstraint(name = "uk_wallet_top_up_code", columnNames = "code"))
@Getter @Setter @NoArgsConstructor
public class WalletTopUp {
    public enum Status { WAITING_PAYMENT, PAID }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "user_id", nullable = false) private Long userId;
    @Column(nullable = false, length = 64) private String code;
    @Column(nullable = false, precision = 15, scale = 2) private BigDecimal amount;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 32, columnDefinition = "varchar(32)") private Status status;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    /** Only how long the code is shown. Money that comes later still goes to the wallet. */
    @Column(name = "expires_at", nullable = false) private Instant expiresAt;
    @Column(name = "paid_at") private Instant paidAt;
    @Version private Long version;
}
