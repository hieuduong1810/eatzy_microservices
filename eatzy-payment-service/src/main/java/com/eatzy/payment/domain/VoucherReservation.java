package com.eatzy.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "voucher_reservations", uniqueConstraints = @UniqueConstraint(name = "uk_voucher_order", columnNames = {"order_id", "voucher_id"}),
        indexes = @Index(name = "idx_voucher_customer_active", columnList = "voucher_id,customer_id,active"))
@Getter @Setter @NoArgsConstructor
public class VoucherReservation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "order_id", nullable = false) private Long orderId;
    @Column(name = "voucher_id", nullable = false) private Long voucherId;
    @Column(name = "customer_id", nullable = false) private Long customerId;
    @Column(nullable = false) private boolean active;
}
