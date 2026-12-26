package com.eatzy.order.domain;

import jakarta.persistence.*;

import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Order entity - Builder Pattern (via Lombok @Builder). Cross-domain references stored as IDs
 * instead of JPA relations.
 */
@Entity
@Table(
        name = "orders",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_order_request",
                        columnNames = {"customer_id", "request_key"}),
        indexes = {
            @Index(name = "idx_order_customer_created", columnList = "customer_id,createdAt"),
            @Index(
                    name = "idx_order_restaurant_status",
                    columnList = "restaurant_id,orderStatus,createdAt"),
            @Index(name = "idx_order_driver_status", columnList = "driver_id,orderStatus"),
            @Index(name = "idx_order_cleanup", columnList = "orderStatus,createdAt"),
            @Index(name = "idx_order_driver_created", columnList = "driver_id,createdAt,id"),
            @Index(name = "idx_order_restaurant_created", columnList = "restaurant_id,createdAt,id")
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Order {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version private Long version;

    @Column(name = "request_key", length = 100)
    private String requestKey;

    @Column(length = 64)
    private String requestFingerprint;

    private String workflowStatus;

    @Column(length = 160)
    private String activeOperation;

    @Column(columnDefinition = "TEXT")
    private String paymentUrl;

    private Long restaurantOwnerId;
    private String customerNameSnapshot;
    private String customerPhoneSnapshot;
    private String restaurantNameSnapshot;

    @Column(precision = 10, scale = 2)
    private BigDecimal driverEarningSnapshot;

    @Column(precision = 10, scale = 2)
    private BigDecimal restaurantEarningSnapshot;

    @Column(precision = 10, scale = 2)
    private BigDecimal distanceSnapshot;

    // Cross-domain: store ID only (was @ManyToOne User in monolith)
    @Column(name = "customer_id")
    private Long customerId;

    // Cross-domain: store ID only (was @ManyToOne Restaurant in monolith)
    @Column(name = "restaurant_id")
    private Long restaurantId;

    // Cross-domain: store ID only (was @ManyToOne User in monolith)
    @Column(name = "driver_id")
    private Long driverId;

    private String orderStatus;

    @Column(columnDefinition = "TEXT")
    private String deliveryAddress;

    @Column(precision = 10, scale = 8)
    private BigDecimal deliveryLatitude;

    @Column(precision = 11, scale = 8)
    private BigDecimal deliveryLongitude;

    @Column(columnDefinition = "TEXT")
    private String specialInstructions;

    @Column(precision = 10, scale = 2)
    private BigDecimal subtotal;

    @Column(precision = 10, scale = 2)
    private BigDecimal deliveryFee;

    @Column(precision = 10, scale = 2)
    private BigDecimal discountAmount;

    @Column(precision = 10, scale = 2)
    private BigDecimal totalAmount;

    private String paymentMethod;
    private String paymentStatus;

    @Column(columnDefinition = "TEXT")
    private String cancellationReason;

    private Instant createdAt;
    private Instant preparingAt;
    private Instant deliveredAt;
    private Instant assignedAt;
    // Mốc bổ sung cho Eatzy Advisor (docs/ai-advisor/14, O2)
    private Instant acceptedAt;
    private Instant readyAt;
    private Instant pickedUpAt;
    private Instant rejectedAt;
    private Instant cancelledAt;
    private String cancelledBy; // CUSTOMER | RESTAURANT | SYSTEM
    private String rejectionCode; // OUT_OF_STOCK | OVERLOADED | CLOSED | OTHER

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL)
    @org.hibernate.annotations.BatchSize(size = 100)
    private List<OrderItem> orderItems;

    // Cross-domain: store voucher IDs (was @ManyToMany Voucher in monolith)
    // Using a simple element collection to store voucher IDs
    @ElementCollection
    @CollectionTable(name = "voucher_order", joinColumns = @JoinColumn(name = "order_id"))
    @Column(name = "voucher_id")
    private List<Long> voucherIds;
}
