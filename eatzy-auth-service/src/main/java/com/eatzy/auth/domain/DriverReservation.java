package com.eatzy.auth.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A released reservation remains as a tombstone against delayed/replayed reserve commands. */
@Entity @Getter @Setter @NoArgsConstructor
@Table(name = "driver_reservations", uniqueConstraints = @UniqueConstraint(columnNames = {"driver_user_id", "order_id"}))
public class DriverReservation {
    @Id @Column(length = 100) private String id;
    @Column(name = "driver_user_id", nullable = false) private Long driverUserId;
    @Column(name = "order_id", nullable = false) private Long orderId;
    @Column(nullable = false, length = 20) private String status;
    public DriverReservation(Long userId, Long orderId, String status) {
        this.id = userId + ":" + orderId; this.driverUserId = userId; this.orderId = orderId; this.status = status;
    }
}
