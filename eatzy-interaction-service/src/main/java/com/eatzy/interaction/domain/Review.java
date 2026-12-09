package com.eatzy.interaction.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity
@Table(name = "reviews")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Review {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "review_target")
    private String reviewTarget;

    @Column(name = "target_name")
    private String targetName;

    private Integer rating;

    @Column(columnDefinition = "TEXT")
    private String comment;

    @Column(columnDefinition = "TEXT")
    private String reply;

    @Column(name = "created_at")
    private Instant createdAt;

    // Eatzy Advisor (docs/ai-advisor/14, I1-I2)
    @Column(name = "restaurant_id")
    private Long restaurantId;

    @Column(name = "replied_at")
    private Instant repliedAt;

    @Column(name = "reply_source")
    private String replySource; // MANUAL | AI_ASSISTED

    @Column(name = "ai_draft_id")
    private Long aiDraftId;
}
