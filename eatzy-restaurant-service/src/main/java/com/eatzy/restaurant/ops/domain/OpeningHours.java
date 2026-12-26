package com.eatzy.restaurant.ops.domain;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "opening_hours", indexes = @Index(name = "ix_oh_rest", columnList = "restaurantId"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class OpeningHours {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long restaurantId;
    private Integer dayOfWeek; // 1=Thứ Hai ... 7=Chủ nhật
    private String openTime;   // "HH:mm"
    private String closeTime;  // "HH:mm"; nhỏ hơn openTime nghĩa là qua đêm
    private Integer seq;
}
