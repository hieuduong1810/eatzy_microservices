package com.eatzy.communication.domain;

import jakarta.persistence.*;
import java.time.Instant;

/** Mapping is also checked by Hibernate/schema tooling; inbox commands use bounded JDBC. */
@Entity
@Table(name = "notification_inbox", uniqueConstraints =
        @UniqueConstraint(name = "uk_notification_delivery_user", columnNames = {"delivery_key", "recipient_user_id"}),
        indexes = {@Index(name = "ix_notification_user_id", columnList = "recipient_user_id,id"),
                @Index(name = "ix_notification_expiry", columnList = "created_at,id")})
public class InboxNotification {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "delivery_key", nullable = false, length = 200) private String deliveryKey;
    @Column(name = "recipient_email", nullable = false) private String recipientEmail;
    @Column(name = "recipient_user_id") private Long recipientUserId;
    @Column(nullable = false, columnDefinition = "MEDIUMTEXT") private String payload;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "read_at") private Instant readAt;
}
