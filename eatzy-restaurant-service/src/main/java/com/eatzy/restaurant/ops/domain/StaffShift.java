package com.eatzy.restaurant.ops.domain;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;

@Entity
@Table(name = "staff_shifts", indexes = @Index(name = "ix_ss_rest", columnList = "restaurantId"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class StaffShift {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long restaurantId;
    private Integer dayOfWeek;
    private String startTime;
    private String endTime;
    private String role; // KITCHEN | PACKING | CASHIER
    private Integer headcount;
    @Column(precision = 10, scale = 2)
    private BigDecimal hourlyWage;
}
