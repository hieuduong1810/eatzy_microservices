package com.eatzy.restaurant.ops.domain;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;

@Entity
@Table(name = "ingredients", indexes = @Index(name = "ix_ing_rest", columnList = "restaurantId"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Ingredient {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long restaurantId;
    private String name;
    private String unit; // g, ml, cai, ...
    @Column(precision = 12, scale = 4)
    private BigDecimal unitCost;
    private Integer shelfLifeDays;
    private Integer packSize;
    private Integer minOrderQty;
    private Long supplierId;
    private Integer safetyDays;
    private Boolean active;
}
