package com.eatzy.restaurant.domain;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

@Entity
@Getter
@Setter
@Table(name = "stock_reservations")
public class StockReservation {
    @Id private Long orderId;
    @Version private Long version;
    private Long restaurantId;

    @Column(length = 64)
    private String fingerprint;

    @Column(nullable = false, length = 20)
    private String state;

    private Instant createdAt = Instant.now();

    @ElementCollection
    @CollectionTable(name = "stock_reservation_items", joinColumns = @JoinColumn(name = "order_id"))
    @MapKeyColumn(name = "dish_id")
    @Column(name = "quantity", nullable = false)
    private Map<Long, Integer> quantities = new TreeMap<>();
}
