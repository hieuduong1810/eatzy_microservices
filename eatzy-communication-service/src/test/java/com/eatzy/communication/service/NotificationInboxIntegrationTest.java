package com.eatzy.communication.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.communication.designpattern.factory.SystemNotification;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_MARIADB", matches = "true")
class NotificationInboxIntegrationTest {
    static DriverManagerDataSource source;
    static JdbcTemplate jdbc;
    NotificationInbox inbox;

    @BeforeAll
    static void migrate() {
        // Hard-coded disposable fixture, never owner DB 3307 or configuration-server credentials.
        source = new DriverManagerDataSource("jdbc:mariadb://127.0.0.1:13317/eatzy_audit_communication",
                "audit", "audit-local-only");
        jdbc = new JdbcTemplate(source);
        org.flywaydb.core.Flyway.configure().dataSource(source).locations("classpath:db/migration")
                .load().migrate();
        var emf = new org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean();
        emf.setDataSource(source);
        emf.setPackagesToScan("com.eatzy.communication.domain");
        emf.setJpaVendorAdapter(new org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter());
        emf.setJpaPropertyMap(java.util.Map.of("hibernate.hbm2ddl.auto", "validate",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl"));
        emf.afterPropertiesSet();
        emf.destroy();
    }

    @BeforeEach
    void setup() {
        jdbc.update("delete from notification_inbox");
        inbox = new NotificationInbox(source, new ObjectMapper().findAndRegisterModules());
    }

    SystemNotification notification(String owner) {
        var n = new SystemNotification();
        n.setType("SYSTEM"); n.setRecipientEmail(owner); n.setMessage("Synthetic notification");
        n.setTimestamp(Instant.now()); n.setTitle("Test");
        return n;
    }

    @Test
    void recycledEmailDoesNotExposePriorOwnersInbox() throws Exception {
        inbox.append("event:old-owner", 1L, notification("reused@example.test"));
        var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("synthetic")
                .header("alg", "RS256").subject("reused@example.test")
                .claim("user", java.util.Map.of("id", 2L)).build();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt));
        try {
            var controller = new com.eatzy.communication.controller.NotificationController(inbox);
            assertThat(controller.list(null, 50).getBody().items()).isEmpty();
        } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
    }

    @Test
    void dedupUsesStableUserIdAcrossEmailChangesAndNeverMergesReusedEmails() {
        long original = inbox.append("event:same", 1L, notification("reused@example.test"));
        assertThat(inbox.append("event:same", 1L, notification("renamed@example.test"))).isEqualTo(original);
        long newOwner = inbox.append("event:same", 2L, notification("reused@example.test"));
        assertThat(newOwner).isNotEqualTo(original);
        assertThat(inbox.list(1L, null, 10).items()).extracting(NotificationInbox.Item::id).containsExactly(original);
        assertThat(inbox.list(2L, null, 10).items()).extracting(NotificationInbox.Item::id).containsExactly(newOwner);
        assertThat(inbox.markRead(2L, original)).isFalse();
    }

    @Test
    void unresolvedLegacyRowsArePreservedButNotAssignedToAnAccountWithTheSameEmail() {
        jdbc.update("insert into notification_inbox(delivery_key,recipient_email,payload,created_at) values (?,?,?,?)",
                "legacy", "reused@example.test", "{}", java.sql.Timestamp.from(Instant.now()));
        long old = jdbc.queryForObject("select id from notification_inbox where delivery_key='legacy'", Long.class);
        assertThat(inbox.list(1L, null, 10).items()).isEmpty();
        assertThat(inbox.markRead(1L, old)).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from notification_inbox where id=? and recipient_user_id is null", Long.class, old)).isEqualTo(1L);
    }

    @Test
    void twentyConcurrentRedeliveriesCreateOneRecordPerRecipient() throws Exception {
        var pool = Executors.newFixedThreadPool(8);
        try {
            var futures = new ArrayList<Future<?>>();
            for (int i = 0; i < 20; i++) futures.add(pool.submit(() ->
                    inbox.append("order-events:0:42", 1L, notification("one@example.test"))));
            for (var future : futures) future.get(15, TimeUnit.SECONDS);
            inbox.append("order-events:0:42", 2L, notification("two@example.test"));
            assertThat(jdbc.queryForObject("select count(*) from notification_inbox", Long.class)).isEqualTo(2L);
            assertThat(inbox.list(1L, null, 50).items()).hasSize(1);
        } finally { pool.shutdownNow(); }
    }

    @Test
    void cursorPaginationHasNoDuplicatesAndNeverReturnsAnotherOwner() {
        for (int i = 0; i < 5; i++) {
            inbox.append("event:" + i, 1L, notification("owner@example.test"));
            inbox.append("other:" + i, 2L, notification("other@example.test"));
        }
        var first = inbox.list(1L, null, 2);
        assertThat(first.hasMore()).isTrue();
        var second = inbox.list(1L, first.nextBeforeId(), 2);
        var last = inbox.list(1L, second.nextBeforeId(), 2);
        var ids = java.util.stream.Stream.of(first, second, last)
                .flatMap(page -> page.items().stream()).map(NotificationInbox.Item::id).toList();
        assertThat(ids).hasSize(5).doesNotHaveDuplicates().isSortedAccordingTo(java.util.Comparator.reverseOrder());
        assertThat(last.hasMore()).isFalse(); assertThat(last.nextBeforeId()).isNull();
        assertThat(first.items()).allSatisfy(item ->
                assertThat(item.notification().get("recipientEmail")).isEqualTo("owner@example.test"));
    }

    @Test
    void readIsOwnerScopedIdempotentAndCannotUnRead() {
        inbox.append("one", 1L, notification("owner@example.test"));
        long id = inbox.list(1L, null, 10).items().get(0).id();
        assertThat(inbox.markRead(2L, id)).isFalse();
        assertThat(inbox.list(1L, null, 10).items().get(0).readAt()).isNull();
        inbox.markRead(1L, id);
        var firstRead = inbox.list(1L, null, 10).items().get(0).readAt();
        inbox.markRead(1L, id);
        assertThat(inbox.list(1L, null, 10).items().get(0).readAt()).isEqualTo(firstRead);
    }

    @Test
    void redisOutageDoesNotLoseInboxAndRestartRetainsIt() {
        var fanout = mock(RedisSocketFanout.class);
        doThrow(new IllegalStateException("synthetic Redis outage")).when(fanout).publish(any(), any(), any(), eq(1L));
        var socket = new WebSocketService(fanout, inbox);
        assertThatThrownBy(() -> socket.pushNotification(notification("owner@example.test"), "orders:0:7", 1L))
                .hasMessageContaining("Redis outage");
        var restarted = new NotificationInbox(source, new ObjectMapper().findAndRegisterModules());
        assertThat(restarted.list(1L, null, 10).items()).hasSize(1);
        reset(fanout);
        socket.pushNotification(notification("owner@example.test"), "orders:0:7", 1L);
        assertThat(restarted.list(1L, null, 10).items()).hasSize(1);
        verify(fanout).publish(eq("owner@example.test"), eq("/queue/system"), any(), eq(1L));
    }

    @Test
    void expiryIsHiddenImmediatelyAndCleanupDeletesAtMostFiveHundredRows() {
        for (int i = 0; i < 501; i++) inbox.append("old:" + i, 1L, notification("owner@example.test"));
        jdbc.update("update notification_inbox set created_at=date_sub(utc_timestamp(), interval 31 day)");
        inbox.append("new", 1L, notification("owner@example.test"));
        assertThat(inbox.list(1L, null, 100).items()).hasSize(1);
        inbox.cleanup();
        assertThat(jdbc.queryForObject("select count(*) from notification_inbox", Long.class)).isEqualTo(2L);
        inbox.cleanup();
        assertThat(jdbc.queryForObject("select count(*) from notification_inbox", Long.class)).isEqualTo(1L);
    }

    @Test
    void invalidPageAndOversizedPayloadAreRejected() {
        assertThatThrownBy(() -> inbox.list(1L, null, 101)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> inbox.list(1L, -1L, 50)).isInstanceOf(IllegalArgumentException.class);
        var n = notification("owner@example.test"); n.setMessage("x".repeat(65537));
        assertThatThrownBy(() -> inbox.append("oversized", 1L, n)).isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("select count(*) from notification_inbox", Long.class)).isZero();
    }
}
