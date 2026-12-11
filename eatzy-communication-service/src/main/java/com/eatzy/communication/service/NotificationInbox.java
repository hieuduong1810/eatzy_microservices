package com.eatzy.communication.service;

import com.eatzy.communication.designpattern.factory.Notification;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class NotificationInbox {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public NotificationInbox(DataSource source, ObjectMapper json) {
        this.jdbc = new JdbcTemplate(source);
        this.jdbc.setQueryTimeout(5);
        this.json = json;
    }

    public record Item(long id, Map<String, Object> notification, Instant createdAt, Instant readAt) {}
    public record Page(List<Item> items, Long nextBeforeId, boolean hasMore) {}

    /** One atomic autocommit statement: committed before Redis publication, with retry deduplication. */
    public long append(String deliveryKey, long recipientId, Notification notification) {
        if (recipientId < 1 || deliveryKey == null || deliveryKey.isBlank() || deliveryKey.length() > 200
                || notification == null || notification.getRecipientEmail() == null
                || notification.getRecipientEmail().isBlank()
                || notification.getRecipientEmail().length() > 255)
            throw new IllegalArgumentException("Valid notification delivery identity required");
        try {
            String payload = json.writeValueAsString(notification);
            if (payload.getBytes(StandardCharsets.UTF_8).length > 65536)
                throw new IllegalArgumentException("Notification payload exceeds 64 KiB");
            jdbc.update("insert into notification_inbox (delivery_key,recipient_user_id,recipient_email,payload,created_at) "
                            + "values (?,?,?,?,?) on duplicate key update id=id",
                    deliveryKey, recipientId, notification.getRecipientEmail(), payload, Timestamp.from(Instant.now()));
            return jdbc.queryForObject("select id from notification_inbox where delivery_key=? and recipient_user_id=?",
                    Long.class, deliveryKey, recipientId);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException("Notification cannot be serialized", e);
        }
    }

    public Page list(long recipientId, Long beforeId, int size) {
        if (recipientId < 1 || size < 1 || size > 100 || (beforeId != null && beforeId < 1))
            throw new IllegalArgumentException("size must be 1..100 and beforeId must be positive");
        var rows = jdbc.query("select id,payload,created_at,read_at from notification_inbox "
                        + "where recipient_user_id=? and id<? and created_at>=? order by id desc limit ?",
                (rs, row) -> {
                    try {
                        var read = rs.getTimestamp("read_at");
                        Map<String, Object> notification = json.readValue(rs.getString("payload"),
                                new TypeReference<Map<String, Object>>() {});
                        notification.put("notificationId", rs.getLong("id"));
                        return new Item(rs.getLong("id"), notification,
                                rs.getTimestamp("created_at").toInstant(), read == null ? null : read.toInstant());
                    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                        throw new IllegalStateException("Stored notification cannot be decoded", e);
                    }
                }, recipientId, beforeId == null ? Long.MAX_VALUE : beforeId,
                Timestamp.from(Instant.now().minus(30, ChronoUnit.DAYS)), size + 1);
        boolean more = rows.size() > size;
        List<Item> items = List.copyOf(rows.subList(0, Math.min(size, rows.size())));
        return new Page(items, more ? items.get(items.size() - 1).id() : null, more);
    }

    /** Owner predicate is in the write itself; repeated reads preserve the first timestamp. */
    public boolean markRead(long recipientId, long id) {
        if (recipientId < 1 || id < 1) throw new IllegalArgumentException("Notification and recipient IDs must be positive");
        return jdbc.update("update notification_inbox set read_at=coalesce(read_at,?) "
                        + "where id=? and recipient_user_id=? and created_at>=?", Timestamp.from(Instant.now()),
                id, recipientId, Timestamp.from(Instant.now().minus(30, ChronoUnit.DAYS))) > 0;
    }

    public void markAllRead(long recipientId) {
        if (recipientId < 1) throw new IllegalArgumentException("Recipient ID must be positive");
        Instant now = Instant.now();
        Timestamp readAt = Timestamp.from(now);
        jdbc.update("update notification_inbox set read_at=? where recipient_user_id=? "
                        + "and read_at is null and created_at between ? and ?",
                readAt, recipientId, Timestamp.from(now.minus(30, ChronoUnit.DAYS)), readAt);
    }

    /** Bounded per replica; SQL row locks make overlapping replica runs safe. */
    @Scheduled(fixedDelayString = "${app.notifications.cleanup-delay-ms:60000}")
    public void cleanup() {
        jdbc.update("delete from notification_inbox where created_at<? order by created_at,id limit 500",
                Timestamp.from(Instant.now().minus(30, ChronoUnit.DAYS)));
    }
}
