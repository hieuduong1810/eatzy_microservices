package com.eatzy.restaurant.ops.domain;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "ingredient_stock")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class IngredientStock {
    @Id
    private Long ingredientId;
    private Long restaurantId;
    @Column(precision = 14, scale = 4)
    private BigDecimal onHandQty;
    private Instant lastStocktakeAt;
    private Instant updatedAt;
}
