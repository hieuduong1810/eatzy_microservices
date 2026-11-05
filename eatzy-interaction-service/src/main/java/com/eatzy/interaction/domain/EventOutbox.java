package com.eatzy.interaction.domain;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Getter
@Setter
@Table(
        name = "event_outbox",
        indexes = @Index(name = "idx_event_outbox_due", columnList = "published,nextAttemptAt"))
public class EventOutbox {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 80)
    private String topic;

    @Column(length = 120)
    private String messageKey;

    @Column(nullable = false, length = 180)
    private String payloadType;

    @Lob
    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String payload;

    private boolean published;
    private int attempts;
    private Instant nextAttemptAt = Instant.now();
    private Instant publishedAt;
}
