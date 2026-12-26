package com.eatzy.restaurant.domain;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.util.List;

@Entity
@Table(name = "dishes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Dish {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version private Long version;

    @ManyToOne
    @JoinColumn(name = "restaurant_id")
    private Restaurant restaurant;

    @ManyToOne
    @JoinColumn(name = "category_id")
    private DishCategory category;

    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(precision = 10, scale = 2)
    private BigDecimal price;

    private String imageUrl;
    private int availabilityQuantity;

    // ---- Thuộc tính vận hành cho Eatzy Advisor (nullable, xem docs/ai-advisor/14, R1) ----
    @Column(precision = 10, scale = 2)
    private BigDecimal costPrice;
    private String perishability; // HIGH | MEDIUM | LOW
    @Column(precision = 3, scale = 2)
    private BigDecimal salvageRate;
    private Integer batchSize;
    private Integer maxDailyQty;
    private Integer prepTimeMinutes;
    private String dishType;
    private Boolean active;
    private java.time.Instant stockUpdatedAt;

    // TODO: orderItems, cartItems thuoc domain Order/Cart -> se giao tiep qua REST API

    @OneToMany(mappedBy = "dish", cascade = CascadeType.REMOVE)
    private List<MenuOptionGroup> menuOptionGroups;
}
