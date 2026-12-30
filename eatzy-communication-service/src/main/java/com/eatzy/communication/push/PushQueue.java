package com.eatzy.communication.push;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** The phones of the users, and one row for each push that a phone has still to get. */
@Repository
public class PushQueue {
    private static final Set<String> PLATFORMS = Set.of("android", "ios");
    private static final Duration FORGET_AFTER = Duration.ofDays(60);
    private static final int MAX_DEVICES = 10;
    private final JdbcTemplate jdbc;

    public PushQueue(DataSource source) {
        this.jdbc = new JdbcTemplate(source);
        this.jdbc.setQueryTimeout(5);
    }

    public record Due(long id, long deviceId, String token, String newsId, String title, String body, String url,
            Instant expiresAt, int attempts) {}

    /** A phone belongs to the account that signed in last. */
    public void register(long userId, PushApp app, String platform, String token) {
        if (userId < 1 || !PLATFORMS.contains(platform) || token == null || !token.matches("[A-Za-z0-9:_.-]{20,512}"))
            throw new IllegalArgumentException("Valid push device required");
        String hash = hash(token);
        Timestamp now = Timestamp.from(now());
        jdbc.update("delete from push_messages where device_id in (select id from push_devices where token_hash=? and user_id<>?)", hash, userId);
        jdbc.update("insert into push_devices (user_id,app,platform,token,token_hash,created_at,last_seen_at) values (?,?,?,?,?,?,?) "
                + "on duplicate key update user_id=values(user_id), app=values(app), platform=values(platform), last_seen_at=values(last_seen_at)",
                userId, app.key(), platform, token, hash, now, now);
        List<Long> devices = jdbc.queryForList("select id from push_devices where user_id=? order by last_seen_at desc, id desc", Long.class, userId);
        devices.stream().skip(MAX_DEVICES).forEach(this::removeDevice);
    }

    public void removeDevice(long id) {
        jdbc.update("delete from push_messages where device_id=?", id);
        jdbc.update("delete from push_devices where id=?", id);
    }

    /** Once per phone, however often the event is delivered. */
    public void add(long userId, String deliveryKey, PushNews news) {
        Instant now = now();
        jdbc.update("insert into push_messages (delivery_key,device_id,news_id,title,body,url,created_at,expires_at,next_attempt_at,attempts) "
                + "select ?,d.id,?,?,?,?,?,?,?,0 from push_devices d where d.user_id=? and d.app=? "
                + "on duplicate key update attempts=push_messages.attempts",
                deliveryKey, news.id(), cut(news.title(), 200), cut(news.body(), 500), news.url(), Timestamp.from(now),
                Timestamp.from(now.plus(news.usefulFor())), Timestamp.from(now), userId, news.app().key());
    }

    /** Takes what is due, so that no other replica sends it while `lease` lasts. */
    public List<Due> claim(int limit, Duration lease) {
        Instant now = now();
        return jdbc.query("select m.id,m.device_id,d.token,m.news_id,m.title,m.body,m.url,m.expires_at,m.attempts "
                + "from push_messages m join push_devices d on d.id=m.device_id "
                + "where m.sent_at is null and m.next_attempt_at<=? and m.expires_at>? order by m.next_attempt_at,m.id limit ?",
                (row, i) -> new Due(row.getLong(1), row.getLong(2), row.getString(3), row.getString(4), row.getString(5),
                        row.getString(6), row.getString(7), row.getTimestamp(8).toInstant(), row.getInt(9)),
                Timestamp.from(now), Timestamp.from(now), limit).stream()
                .filter(due -> jdbc.update("update push_messages set attempts=attempts+1, next_attempt_at=? where id=? and attempts=? and sent_at is null",
                        Timestamp.from(now.plus(lease)), due.id(), due.attempts()) == 1)
                .toList();
    }

    /** Kept until it expires, so that the same event delivered again is not sent again. */
    public void sent(long id) { jdbc.update("update push_messages set sent_at=? where id=?", Timestamp.from(now()), id); }

    public void retryAfter(long id, Duration wait) {
        jdbc.update("update push_messages set next_attempt_at=? where id=?", Timestamp.from(now().plus(wait)), id);
    }

    public void cleanup() {
        // A day longer than they are useful: that long an event may be delivered again
        jdbc.update("delete from push_messages where expires_at<?", Timestamp.from(now().minus(Duration.ofDays(1))));
        jdbc.queryForList("select id from push_devices where last_seen_at<? limit 200", Long.class,
                Timestamp.from(now().minus(FORGET_AFTER))).forEach(this::removeDevice);
    }

    /** As exact as the columns: rounded up there, a time of now would not have come yet. */
    private static Instant now() { return Instant.now().truncatedTo(ChronoUnit.MILLIS); }

    private static String cut(String value, int length) {
        return value.length() <= length ? value : value.substring(0, length - 1) + "…";
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
