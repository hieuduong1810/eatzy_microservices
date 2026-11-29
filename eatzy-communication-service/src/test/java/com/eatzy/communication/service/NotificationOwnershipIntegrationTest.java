package com.eatzy.communication.service;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.communication.controller.NotificationController;
import com.eatzy.communication.designpattern.factory.SystemNotification;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;

/** Actual controller/JDBC ownership SQL without Docker. MariaDB/Flyway compatibility is separate. */
class NotificationOwnershipIntegrationTest {
    SingleConnectionDataSource source;
    JdbcTemplate jdbc;
    NotificationInbox inbox;
    MockMvc http;

    @BeforeEach void setup() {
        source = new SingleConnectionDataSource("jdbc:h2:mem:inbox-" + UUID.randomUUID() + ";MODE=MariaDB", "sa", "", true);
        jdbc = new JdbcTemplate(source);
        jdbc.execute("create table notification_inbox(id bigint auto_increment primary key, delivery_key varchar(200) not null, "
                + "recipient_user_id bigint null, recipient_email varchar(255) not null, payload mediumtext not null, "
                + "created_at datetime(6) not null, read_at datetime(6), unique(delivery_key,recipient_user_id))");
        var json = new ObjectMapper().findAndRegisterModules();
        inbox = new NotificationInbox(source, json);
        http = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new NotificationController(inbox))
                .setControllerAdvice(new com.eatzy.common.config.FormatRestResponse())
                .setMessageConverters(new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter(json)).build();
    }

    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); source.destroy(); }

    void login(long id, String email) {
        var jwt = Jwt.withTokenValue("synthetic").header("alg", "RS256").subject(email).claim("user", Map.of("id", id)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    SystemNotification notification(String email) {
        var value = new SystemNotification();
        value.setRecipientEmail(email); value.setType("SYSTEM"); value.setMessage("Synthetic owner-only message");
        value.setTimestamp(Instant.now()); value.setTitle("Synthetic");
        return value;
    }

    @Test void reusedEmailCannotReadOrMarkPriorAccountsNotification() throws Exception {
        long id = inbox.append("event:old", 1L, notification("reused@example.test"));
        login(2L, "reused@example.test");
        http.perform(get("/api/v1/notifications").param("userId", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
        http.perform(put("/api/v1/notifications/" + id + "/read"))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        assertThat(inbox.list(1L, null, 10).items().get(0).readAt()).isNull();
    }

    @Test void identityAndDedupSurviveAChangedDeliveryEmail() throws Exception {
        long original = inbox.append("event:one", 1L, notification("old@example.test"));
        assertThat(inbox.append("event:one", 1L, notification("new@example.test"))).isEqualTo(original);
        login(1L, "new@example.test");
        http.perform(get("/api/v1/notifications"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].id").value(original));
        assertThat(jdbc.queryForObject("select count(*) from notification_inbox", Long.class)).isEqualTo(1L);
    }

    @Test void reusedAddressDoesNotMergeTwoImmutableRecipients() {
        long first = inbox.append("event:one", 1L, notification("reused@example.test"));
        long second = inbox.append("event:one", 2L, notification("reused@example.test"));
        assertThat(first).isNotEqualTo(second);
        assertThat(inbox.list(1L, null, 10).items()).extracting(NotificationInbox.Item::id).containsExactly(first);
        assertThat(inbox.list(2L, null, 10).items()).extracting(NotificationInbox.Item::id).containsExactly(second);
    }

    @Test void unresolvedLegacyNotificationIsPreservedWithoutGuessingOwnership() throws Exception {
        jdbc.update("insert into notification_inbox(delivery_key,recipient_email,payload,created_at) values(?,?,?,?)",
                "legacy", "reused@example.test", "{}", java.sql.Timestamp.from(Instant.now()));
        login(1L, "reused@example.test");
        http.perform(get("/api/v1/notifications")).andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
        assertThat(jdbc.queryForObject("select count(*) from notification_inbox where recipient_user_id is null", Long.class)).isEqualTo(1L);
    }
}
