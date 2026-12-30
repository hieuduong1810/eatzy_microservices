package com.eatzy.communication.push;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** The migration and the statements, on H2 in the mode of MySQL. */
class PushQueueTest {
    static final Duration LEASE = Duration.ofSeconds(60);
    static final String PHONE = "phone-one:token_abcdefghijklmnop";
    static final String OTHER = "phone-two:token_abcdefghijklmnop";
    JdbcTemplate jdbc;
    PushQueue queue;

    @BeforeEach
    void setup() throws Exception {
        var source = new DriverManagerDataSource("jdbc:h2:mem:push" + System.nanoTime() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(source);
        String sql = Files.readString(Path.of("src/main/resources/db/migration/V4__push_devices.sql")).replaceAll("(?m)^--.*$", "");
        for (String statement : sql.split(";")) if (!statement.isBlank()) jdbc.execute(statement);
        queue = new PushQueue(source);
    }

    static PushNews news(PushApp app) { return new PushNews(app, "order-1", "Title", "Body", app.order(1), Duration.ofMinutes(5)); }

    @Test
    void everyPhoneOfTheAppGetsTheNewsOnceHoweverOftenTheEventComes() {
        queue.register(1, PushApp.CUSTOMER, "android", PHONE);
        queue.register(1, PushApp.CUSTOMER, "android", OTHER);
        queue.register(1, PushApp.DRIVER, "android", "another-app:token_abcdefghij");
        queue.add(1, "event:1", news(PushApp.CUSTOMER));
        queue.add(1, "event:1", news(PushApp.CUSTOMER));
        var due = queue.claim(10, LEASE);
        assertThat(due).extracting(PushQueue.Due::token).containsExactlyInAnyOrder(PHONE, OTHER);
        due.forEach(one -> queue.sent(one.id()));
        queue.add(1, "event:1", news(PushApp.CUSTOMER));
        assertThat(queue.claim(10, LEASE)).isEmpty();
    }

    @Test
    void whatIsClaimedIsNotSentAgainUntilTheLeaseEnds() {
        queue.register(1, PushApp.CUSTOMER, "android", PHONE);
        queue.add(1, "event:1", news(PushApp.CUSTOMER));
        var due = queue.claim(10, LEASE);
        assertThat(due).hasSize(1);
        assertThat(queue.claim(10, LEASE)).isEmpty();
        queue.retryAfter(due.get(0).id(), Duration.ofSeconds(-1));
        assertThat(queue.claim(10, LEASE)).extracting(PushQueue.Due::attempts).containsExactly(1);
    }

    @Test
    void phoneOfTheNextAccountHearsNothingOfTheOneBefore() {
        queue.register(1, PushApp.CUSTOMER, "android", PHONE);
        queue.add(1, "event:1", news(PushApp.CUSTOMER));
        queue.register(2, PushApp.CUSTOMER, "android", PHONE);
        assertThat(queue.claim(10, LEASE)).isEmpty();
        queue.add(1, "event:2", news(PushApp.CUSTOMER));
        assertThat(queue.claim(10, LEASE)).isEmpty();
        queue.add(2, "event:3", news(PushApp.CUSTOMER));
        var due = queue.claim(10, LEASE);
        assertThat(due).hasSize(1);
        queue.removeDevice(due.get(0).deviceId());
        assertThat(jdbc.queryForObject("select count(*) from push_devices", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from push_messages", Integer.class)).isZero();
    }

    @Test
    void oldNewsIsNotSent() {
        queue.register(1, PushApp.CUSTOMER, "android", PHONE);
        queue.add(1, "event:1", news(PushApp.CUSTOMER));
        jdbc.update("update push_messages set expires_at=?", Timestamp.from(Instant.now().minusSeconds(1)));
        assertThat(queue.claim(10, LEASE)).isEmpty();
        jdbc.update("update push_messages set expires_at=?", Timestamp.from(Instant.now().minus(Duration.ofDays(2))));
        jdbc.update("update push_devices set last_seen_at=?", Timestamp.from(Instant.now().minus(Duration.ofDays(61))));
        queue.cleanup();
        assertThat(jdbc.queryForObject("select count(*) from push_messages", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from push_devices", Integer.class)).isZero();
    }

    @Test
    void anAccountKeepsItsTenLatestPhones() {
        for (int i = 10; i < 22; i++) queue.register(1, PushApp.CUSTOMER, "android", "phone-" + i + ":token_abcdefghijkl");
        assertThat(jdbc.queryForObject("select count(*) from push_devices", Integer.class)).isEqualTo(10);
    }

    @Test
    void strangeTokensAreRefused() {
        for (String token : List.of("short", "with space and more characters", ""))
            assertThatThrownBy(() -> queue.register(1, PushApp.CUSTOMER, "android", token)).isInstanceOf(IllegalArgumentException.class);
    }
}
