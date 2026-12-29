package com.eatzy.restaurant.kafka;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.restaurant.domain.EventOutbox;
import com.eatzy.restaurant.repository.EventOutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManagerFactory;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

import javax.sql.DataSource;

/** Real SQL lease/rollback/recovery protocol, without an outer test transaction. */
@SpringJUnitConfig(OutboxLeaseIntegrationTest.Config.class)
class OutboxLeaseIntegrationTest {
    @Autowired EventOutboxRepository rows;
    @Autowired PlatformTransactionManager manager;
    final Instant due = Instant.parse("2020-01-01T00:00:00Z");
    final Instant now = Instant.parse("2021-01-01T00:00:00Z");

    @BeforeEach
    void clean() {
        rows.deleteAll();
    }

    @AfterEach
    void after() {
        rows.deleteAll();
    }

    TransactionTemplate tx() {
        return new TransactionTemplate(manager);
    }

    EventOutbox seed(Instant when) {
        var row = new EventOutbox();
        row.setTopic("synthetic-events");
        row.setMessageKey(UUID.randomUUID().toString());
        row.setPayloadType("java.util.Map");
        row.setPayload("{\"value\":1}");
        row.setNextAttemptAt(when);
        return rows.saveAndFlush(row);
    }

    List<EventOutbox> dueAt(Instant instant) {
        return rows.findDue(instant, PageRequest.of(0, 50));
    }

    @Test
    void expiredFailureDoesNotJumpAheadOfOlderReadyWork() {
        var poison = seed(due);
        var healthy = seed(due.plusSeconds(1));
        var lease = now.plusSeconds(30);
        assertThat(tx().<Integer>execute(s -> rows.claim(poison.getId(), now, lease))).isEqualTo(1);
        assertThat(dueAt(lease.plusSeconds(1)))
                .extracting(EventOutbox::getId)
                .containsExactly(healthy.getId(), poison.getId());
    }

    @Test
    void twoReplicasCannotBothClaimTheSameDueRow() throws Exception {
        var row = seed(due);
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> claim =
                    () -> {
                        barrier.await(10, TimeUnit.SECONDS);
                        return tx().execute(s -> rows.claim(row.getId(), now, now.plusSeconds(30)));
                    };
            var a = pool.submit(claim);
            var b = pool.submit(claim);
            assertThat(List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(1, 0);
            assertThat(rows.findById(row.getId()).orElseThrow().getAttempts()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void abandonedClaimCanBeRecoveredOnlyAfterItsLeaseExpires() {
        var row = seed(due);
        var lease = now.plusSeconds(30);
        assertThat(tx().<Integer>execute(s -> rows.claim(row.getId(), now, lease))).isEqualTo(1);
        assertThat(dueAt(now.plusSeconds(29))).isEmpty();
        assertThat(
                        tx().<Integer>execute(
                                        s ->
                                                rows.claim(
                                                        row.getId(),
                                                        now.plusSeconds(29),
                                                        lease.plusSeconds(30))))
                .isZero();
        assertThat(
                        tx().<Integer>execute(
                                        s ->
                                                rows.claim(
                                                        row.getId(),
                                                        lease.plusSeconds(1),
                                                        lease.plusSeconds(31))))
                .isEqualTo(1);
        assertThat(rows.findById(row.getId()).orElseThrow().getAttempts()).isEqualTo(2);
        assertThat(tx().<Integer>execute(s -> rows.acknowledge(row.getId(), lease.plusSeconds(2))))
                .isEqualTo(1);
        assertThat(dueAt(lease.plusSeconds(100))).isEmpty();
    }

    @Test
    void failedClaimTransactionRestoresTheOriginalLeaseAndAttemptCount() {
        var row = seed(due);
        assertThatThrownBy(
                        () ->
                                tx().executeWithoutResult(
                                                s -> {
                                                    rows.claim(
                                                            row.getId(), now, now.plusSeconds(30));
                                                    throw new IllegalStateException(
                                                            "Synthetic SQL failure");
                                                }))
                .isInstanceOf(IllegalStateException.class);
        var stored = rows.findById(row.getId()).orElseThrow();
        assertThat(stored.getAttempts()).isZero();
        assertThat(stored.getNextAttemptAt()).isEqualTo(due);
        assertThat(dueAt(now)).hasSize(1);
    }

    @Test
    void brokerSuccessFollowedByLostSqlAckReplaysWithTheSameEventIdOutsideSqlTransaction() {
        var row = seed(due);
        var faulty =
                mock(EventOutboxRepository.class, org.mockito.AdditionalAnswers.delegatesTo(rows));
        doAnswer(
                        call -> {
                            rows.acknowledge(row.getId(), call.getArgument(1));
                            throw new IllegalStateException("Synthetic failure after ack SQL");
                        })
                .when(faulty)
                .acknowledge(eq(row.getId()), any(Instant.class));
        KafkaTemplate<String, Object> kafka = mock(KafkaTemplate.class);
        var deliveries = new ArrayList<ProducerRecord<String, Object>>();
        when(kafka.send(any(ProducerRecord.class)))
                .thenAnswer(
                        call -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            deliveries.add(call.getArgument(0));
                            return CompletableFuture.completedFuture(null);
                        });
        new EventOutboxPublisher(faulty, kafka, new ObjectMapper(), manager).publishDue();
        assertThat(rows.findById(row.getId()).orElseThrow().isPublished()).isFalse();
        tx().executeWithoutResult(
                        s -> {
                            var expired = rows.findById(row.getId()).orElseThrow();
                            expired.setNextAttemptAt(due);
                            rows.saveAndFlush(expired);
                        });
        new EventOutboxPublisher(rows, kafka, new ObjectMapper(), manager).publishDue();
        assertThat(rows.findById(row.getId()).orElseThrow().isPublished()).isTrue();
        assertThat(deliveries).hasSize(2);
        var expected = "restaurant-outbox:" + row.getId();
        for (var record : deliveries)
            assertThat(
                            new String(
                                    record.headers().lastHeader("event-id").value(),
                                    StandardCharsets.UTF_8))
                    .isEqualTo(expected);
        assertThat(rows.findById(row.getId()).orElseThrow().getAttempts()).isEqualTo(2);
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = EventOutboxRepository.class)
    static class Config {
        @Bean
        DataSource dataSource() {
            if ("true".equals(System.getenv("EATZY_AUDIT_MARIADB")))
                return new DriverManagerDataSource(
                        "jdbc:mariadb://127.0.0.1:13317/eatzy_audit", "audit", "audit-local-only");
            return new DriverManagerDataSource(
                    "jdbc:h2:mem:outbox-restaurant;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000", "sa", "");
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var f = new LocalContainerEntityManagerFactoryBean();
            f.setDataSource(ds);
            f.setPackagesToScan("com.eatzy.restaurant.domain");
            f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            f.setJpaPropertyMap(
                    Map.of(
                            "hibernate.hbm2ddl.auto",
                            "create-drop",
                            // The other tests use the same database, with the column names of the real one
                            "hibernate.physical_naming_strategy",
                            org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl.class.getName()));
            return f;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory emf) {
            return new JpaTransactionManager(emf);
        }
    }
}
