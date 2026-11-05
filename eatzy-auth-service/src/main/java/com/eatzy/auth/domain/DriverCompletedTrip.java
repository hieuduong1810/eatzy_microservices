package com.eatzy.auth.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.Instant;

@Entity
@Table(name = "driver_completed_trips")
@Getter
@NoArgsConstructor
public class DriverCompletedTrip {
    @Id private Long orderId;
    @Column(nullable = false) private Long driverUserId;
    @Column(nullable = false) private Instant completedAt;
    public DriverCompletedTrip(Long orderId, Long driverUserId) {
        this.orderId = orderId;
        this.driverUserId = driverUserId;
        this.completedAt = Instant.now();
    }
}
