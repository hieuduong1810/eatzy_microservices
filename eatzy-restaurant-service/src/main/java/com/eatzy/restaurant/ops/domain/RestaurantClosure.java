package com.eatzy.restaurant.ops.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDate;

@Entity
@Table(name = "restaurant_closures", indexes = @Index(name = "ix_rc_rest", columnList = "restaurantId,closureDate"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RestaurantClosure {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long restaurantId;
    private LocalDate closureDate;
    private String reason;
}
