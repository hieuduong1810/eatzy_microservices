package com.eatzy.restaurant.domain;

import com.eatzy.common.security.StoreRole;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** An account that works for a store beside its owner. */
@Entity
@Table(
        name = "restaurant_staff",
        uniqueConstraints = @UniqueConstraint(name = "uk_restaurant_staff_user", columnNames = "user_id"))
@Getter
@Setter
@NoArgsConstructor
public class RestaurantStaff {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "restaurant_id", nullable = false)
    private Long restaurantId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "varchar(20)", nullable = false)
    private StoreRole role;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    public RestaurantStaff(Long restaurantId, Long userId, StoreRole role) {
        this.restaurantId = restaurantId;
        this.userId = userId;
        this.role = role;
        this.active = true;
        this.createdAt = Instant.now();
    }
}
