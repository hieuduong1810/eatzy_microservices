package com.eatzy.order.kafka;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.order.domain.OrderOutboxEvent;
import com.eatzy.order.repository.OrderOutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_MARIADB", matches = "true")
@SpringJUnitConfig(OutboxLeaseIntegrationTest.Config.class)
class OutboxLeaseProcessCrashIntegrationTest {
    @Autowired OrderOutboxRepository rows;
    @Autowired PlatformTransactionManager manager;

    @BeforeEach
    void clean() {
        rows.deleteAll();
    }

    @AfterEach
    void after() {
        rows.deleteAll();
    }

    @ParameterizedTest
    @ValueSource(strings = {"before-commit", "after-commit"})
    @Timeout(40)
    void killedSqlLeaseWorkerDoesNotLoseTheEvent(String phase) throws Exception {
        var row = new OrderOutboxEvent();
        row.setTopic("synthetic-crash-events");
        row.setMessageKey("synthetic-order");
        row.setPayloadType("java.util.Map");
        row.setPayload("{\"value\":1}");
        row.setNextAttemptAt(Instant.EPOCH);
        row = rows.saveAndFlush(row);
        Long id = row.getId();
        Path directory = Path.of("build", "review").toAbsolutePath();
        Files.createDirectories(directory);
        Path marker = directory.resolve("outbox-child-" + UUID.randomUUID() + ".ready");
        Path output = directory.resolve(marker.getFileName() + ".log");
        String java =
                Path.of(
                                System.getProperty("java.home"),
                                "bin",
                                System.getProperty("os.name").startsWith("Windows")
                                        ? "java.exe"
                                        : "java")
                        .toString();
        String classpath =
                String.join(
                        System.getProperty("path.separator"),
                        location(OutboxClaimCrashFixture.class),
                        location(Class.forName("org.mariadb.jdbc.Driver")),
                        location(org.slf4j.LoggerFactory.class));
        Process child =
                new ProcessBuilder(
                                java,
                                "-Xmx64m",
                                "-cp",
                                classpath,
                                OutboxClaimCrashFixture.class.getName(),
                                marker.toString(),
                                id.toString(),
                                phase)
                        .directory(Path.of(System.getProperty("user.dir")).toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(output.toFile())
                        .start();
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (!Files.exists(marker) && child.isAlive() && System.nanoTime() < deadline)
                Thread.sleep(50);
            assertThat(Files.exists(marker))
                    .as("Child reached its SQL kill point; inspect %s", output)
                    .isTrue();
            assertThat(Files.readString(marker)).isEqualTo(phase);
            child.destroyForcibly();
            assertThat(child.waitFor(10, TimeUnit.SECONDS)).isTrue();
            assertThat(child.isAlive()).isFalse();
            var recovered = rows.findById(id).orElseThrow();
            assertThat(recovered.isPublished()).isFalse();
            assertThat(recovered.getAttempts()).isEqualTo(phase.equals("after-commit") ? 1 : 0);
            if (phase.equals("after-commit"))
                assertThat(
                                rows.findDue(
                                        recovered.getNextAttemptAt().minusMillis(1),
                                        PageRequest.of(0, 50)))
                        .isEmpty();
            long recoveryDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (rows.findDue(Instant.now(), PageRequest.of(0, 50)).isEmpty()
                    && System.nanoTime() < recoveryDeadline) Thread.sleep(50);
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
            new OrderOutboxPublisher(rows, kafka, new ObjectMapper(), manager).publishDue();
            assertThat(rows.findById(id).orElseThrow().isPublished()).isTrue();
            assertThat(deliveries).hasSize(1);
            assertThat(
                            new String(
                                    deliveries.get(0).headers().lastHeader("event-id").value(),
                                    StandardCharsets.UTF_8))
                    .isEqualTo("order-outbox:" + id);
            assertThat(rows.findById(id).orElseThrow().getAttempts())
                    .isEqualTo(phase.equals("after-commit") ? 2 : 1);
        } finally {
            if (child.isAlive()) {
                child.destroyForcibly();
                child.waitFor(10, TimeUnit.SECONDS);
            }
            Files.deleteIfExists(marker);
        }
    }

    String location(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
}
