package com.eatzy.restaurant.ops.domain;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "suppliers", indexes = @Index(name = "ix_supplier_rest", columnList = "restaurantId"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Supplier {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long restaurantId;
    private String name;
    private String phone;
    private Integer leadTimeDays;
    private String orderCutoffTime; // "HH:mm"
    private String note;
}
