package com.eatzy.restaurant.ops.domain;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;

@Entity
@Table(name = "dish_ingredients", uniqueConstraints = @UniqueConstraint(columnNames = {"dishId", "ingredientId"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DishIngredient {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long dishId;
    private Long ingredientId;
    @Column(precision = 12, scale = 4)
    private BigDecimal qtyPerPortion;
    @Column(precision = 5, scale = 4)
    private BigDecimal wastePct;
}
