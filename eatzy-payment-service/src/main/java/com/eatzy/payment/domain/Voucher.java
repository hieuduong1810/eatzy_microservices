package com.eatzy.payment.domain;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Entity
@Table(name = "vouchers")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Voucher {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false, length = 100)
    private String code;

    @Version private Long version;

    @Column(columnDefinition = "TEXT")
    private String description;

    private String discountType;

    @Column(precision = 10, scale = 2)
    private BigDecimal discountValue;

    @Column(precision = 10, scale = 2)
    private BigDecimal minOrderValue;

    @Column(precision = 10, scale = 2)
    private BigDecimal maxDiscountAmount;

    private Integer usageLimitPerUser;
    private Instant startDate;
    private Instant endDate;
    private Integer totalQuantity;
    private Integer remainingQuantity;

    @Column(name = "active")
    @Builder.Default
    private Boolean active = true;

    // Eatzy Advisor (docs/ai-advisor/14, P1): voucher theo món, khung giờ, nguồn tạo
    private Long dishId;
    private Integer startHour;
    private Integer endHour;
    private String daysOfWeek; // "1,2,3"
    private String source; // MANUAL | AI_ADVISOR

    // Cross-domain mapping: store restaurant IDs 
    @ElementCollection
    @CollectionTable(name = "voucher_restaurant", joinColumns = @JoinColumn(name = "voucher_id"))
    @Column(name = "restaurant_id")
    private List<Long> restaurantIds;
}
