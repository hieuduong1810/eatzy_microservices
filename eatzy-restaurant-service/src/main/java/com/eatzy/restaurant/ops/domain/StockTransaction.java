package com.eatzy.restaurant.ops.domain;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "stock_transactions", indexes = {
        @Index(name = "ix_stx_rest_ing_ts", columnList = "restaurantId,ingredientId,ts"),
        @Index(name = "ix_stx_order", columnList = "sourceOrderId")})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class StockTransaction {
    public enum Type { RECEIPT, STOCKTAKE, WASTE, ADJUST, CONSUMPTION }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long restaurantId;
    private Long ingredientId;
    @Enumerated(EnumType.STRING)
    private Type type;
    @Column(precision = 14, scale = 4)
    private BigDecimal qty; // RECEIPT/CONSUMPTION/WASTE: số lượng; STOCKTAKE: tồn đếm được; ADJUST: có dấu
    @Column(precision = 12, scale = 4)
    private BigDecimal unitCost;
    private Instant ts;
    private String note;
    private Long createdBy;
    private Long sourceOrderId;
}
