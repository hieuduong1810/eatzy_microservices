package com.eatzy.communication.kafka;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.communication.config.KafkaConfig;

import org.apache.kafka.clients.admin.*;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.common.serialization.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.kafka.core.*;
import org.springframework.kafka.listener.MessageListener;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_KAFKA", matches = "true")
class KafkaDeliveryIntegrationTest {
    @Test
    void reviewedDltReplayIsDryByDefaultPreservesIdentityAndRejectsDrift(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        String topic = "audit-replay-" + UUID.randomUUID(), broker = "127.0.0.1:19092";
        try (var admin = Admin.create(Map.of("bootstrap.servers", broker))) {
            admin.createTopics(List.of(new NewTopic(topic, 1, (short) 1), new NewTopic(topic + ".DLT", 1, (short) 1)))
                    .all().get(20, TimeUnit.SECONDS);
        }
        byte[] original = "{broken-json private@example.test".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] corrected = "{\"orderId\":42,\"newStatus\":\"READY\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.nio.file.Files.write(directory.resolve("fixed.json"), corrected);
        var headers = new org.apache.kafka.common.header.internals.RecordHeaders();
        headers.add("event-id", "order-outbox:synthetic-replay".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        headers.add("__TypeId__", "java.io.File".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        headers.add(org.springframework.kafka.support.KafkaHeaders.DLT_ORIGINAL_TOPIC, topic.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        headers.add(org.springframework.kafka.support.KafkaHeaders.DLT_ORIGINAL_PARTITION, java.nio.ByteBuffer.allocate(4).putInt(0).array());
        headers.add(org.springframework.kafka.support.KafkaHeaders.DLT_EXCEPTION_FQCN, "synthetic-deserialization-error".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try (var producer = new org.apache.kafka.clients.producer.KafkaProducer<byte[], byte[]>(Map.of("bootstrap.servers", broker),
                new ByteArraySerializer(), new ByteArraySerializer())) {
            producer.send(new org.apache.kafka.clients.producer.ProducerRecord<>(topic + ".DLT", 0, null,
                    "synthetic-key".getBytes(java.nio.charset.StandardCharsets.UTF_8), original, headers)).get(10, TimeUnit.SECONDS);
        }
        var bytes = new java.io.ByteArrayOutputStream();
        var output = new java.io.PrintStream(bytes, true, java.nio.charset.StandardCharsets.UTF_8);
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        com.eatzy.communication.tools.DltReplayTool.run(new com.eatzy.communication.tools.DltReplayTool.Plan(
                broker, topic + ".DLT", 0, 0L, false, null, null, null, null), directory, output);
        assertThat(json.readTree(bytes.toString(java.nio.charset.StandardCharsets.UTF_8)).path("validForReplay").asBoolean()).isFalse();
        assertThat(bytes.toString(java.nio.charset.StandardCharsets.UTF_8)).doesNotContain("private@example.test", "broken-json");
        bytes.reset();
        com.eatzy.communication.tools.DltReplayTool.run(new com.eatzy.communication.tools.DltReplayTool.Plan(
                broker, topic + ".DLT", 0, 0L, false, null, null, "fixed.json", "java.util.LinkedHashMap"), directory, output);
        var preview = json.readTree(bytes.toString(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(preview.path("validForReplay").asBoolean()).isTrue();
        try (var consumer = new KafkaConsumer<byte[], byte[]>(Map.of("bootstrap.servers", broker, "enable.auto.commit", false),
                new ByteArrayDeserializer(), new ByteArrayDeserializer())) {
            var target = new org.apache.kafka.common.TopicPartition(topic, 0);
            consumer.assign(List.of(target));
            assertThat(consumer.endOffsets(List.of(target)).get(target)).isZero();
            assertThatThrownBy(() -> com.eatzy.communication.tools.DltReplayTool.run(
                    new com.eatzy.communication.tools.DltReplayTool.Plan(broker, topic + ".DLT", 0, 0L, true,
                            "0".repeat(64), preview.path("payloadSha256").asText(), "fixed.json", "java.util.LinkedHashMap"), directory, output))
                    .hasMessageContaining("changed since preview");
            assertThat(consumer.endOffsets(List.of(target)).get(target)).isZero();
            com.eatzy.communication.tools.DltReplayTool.run(new com.eatzy.communication.tools.DltReplayTool.Plan(
                    broker, topic + ".DLT", 0, 0L, true, preview.path("sourceSha256").asText(),
                    preview.path("payloadSha256").asText(), "fixed.json", "java.util.LinkedHashMap"), directory, output);
            consumer.seek(target, 0L);
            ConsumerRecord<byte[], byte[]> replay = null;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (replay == null && System.nanoTime() < deadline)
                for (var row : consumer.poll(Duration.ofMillis(300))) replay = row;
            assertThat(replay).isNotNull();
            assertThat(replay.value()).isEqualTo(corrected);
            assertThat(replay.key()).isEqualTo("synthetic-key".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertThat(replay.headers().lastHeader("event-id").value())
                    .isEqualTo("order-outbox:synthetic-replay".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertThat(replay.headers().lastHeader(org.springframework.kafka.support.KafkaHeaders.DLT_EXCEPTION_FQCN)).isNull();
            try (var decoder = new org.springframework.kafka.support.serializer.JsonDeserializer<Object>()) {
                decoder.configure(Map.of("spring.json.trusted.packages", "com.eatzy.common.event"), false);
                assertThat(decoder.deserialize(topic, replay.headers(), replay.value()))
                        .isInstanceOf(Map.class);
            }
            assertThat(consumer.endOffsets(List.of(target)).get(target)).isEqualTo(1L);
        }
    }

    @Test
    void malformedJsonAndUntrustedTypePreserveRawBytesInDltAndDoNotBlockNextRecord() throws Exception {
        String broker = "127.0.0.1:19092", topic = "audit-bytes-" + UUID.randomUUID(), group = "audit-" + UUID.randomUUID();
        try (var admin = Admin.create(Map.of("bootstrap.servers", broker))) {
            admin.createTopics(List.of(new NewTopic(topic, 1, (short) 1), new NewTopic(topic + ".DLT", 1, (short) 1)))
                    .all().get(20, TimeUnit.SECONDS);
        }
        var producer = new DefaultKafkaProducerFactory<String, Object>(Map.of("bootstrap.servers", broker),
                new StringSerializer(), com.eatzy.common.config.KafkaFailureConfiguration.valueSerializer());
        var kafka = new KafkaTemplate<>(producer);
        var json = new org.springframework.kafka.support.serializer.JsonDeserializer<Object>();
        json.configure(Map.of("spring.json.trusted.packages", "com.eatzy.common.event",
                "spring.json.value.default.type", "java.util.Map"), false);
        var consumers = new DefaultKafkaConsumerFactory<String, Object>(Map.of(
                "bootstrap.servers", broker, "group.id", group, "auto.offset.reset", "earliest", "enable.auto.commit", false),
                new StringDeserializer(), new org.springframework.kafka.support.serializer.ErrorHandlingDeserializer<>(json));
        var factory = new KafkaConfig().kafkaListenerContainerFactory(consumers,
                new com.eatzy.common.config.KafkaFailureConfiguration().eatzyKafkaErrorHandler(kafka));
        var container = factory.createContainer(topic);
        var good = new AtomicInteger();
        var invalidReachedListener = new AtomicInteger();
        container.setupMessageListener((MessageListener<String, Object>) record -> {
            if ("good".equals(record.key())) good.incrementAndGet();
            else invalidReachedListener.incrementAndGet();
        });
        byte[] malformed = "{broken-json".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] untrusted = "{\"path\":\"synthetic\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try (var dlt = new KafkaConsumer<String, byte[]>(Map.of("bootstrap.servers", broker,
                "group.id", group + "-dlt", "auto.offset.reset", "earliest"),
                new StringDeserializer(), new ByteArrayDeserializer())) {
            dlt.subscribe(List.of(topic + ".DLT"));
            container.start();
            var bad = new org.apache.kafka.clients.producer.ProducerRecord<String, Object>(topic, "bad-json", malformed);
            bad.headers().add("event-id", "order-outbox:synthetic".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            kafka.send(bad).get(10, TimeUnit.SECONDS);
            var hostile = new org.apache.kafka.clients.producer.ProducerRecord<String, Object>(topic, "bad-type", untrusted);
            hostile.headers().add("__TypeId__", "java.io.File".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            kafka.send(hostile).get(10, TimeUnit.SECONDS);
            kafka.send(topic, "good", Map.of("id", 1)).get(10, TimeUnit.SECONDS);
            var recovered = new HashMap<String, ConsumerRecord<String, byte[]>>();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(40);
            while (System.nanoTime() < deadline && (recovered.size() < 2 || good.get() != 1)) {
                for (var record : dlt.poll(Duration.ofMillis(300))) recovered.put(record.key(), record);
            }
            assertThat(recovered).hasSize(2);
            assertThat(recovered.get("bad-json").value()).isEqualTo(malformed);
            assertThat(recovered.get("bad-type").value()).isEqualTo(untrusted);
            assertThat(recovered.get("bad-json").headers().lastHeader("event-id").value())
                    .isEqualTo("order-outbox:synthetic".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertThat(invalidReachedListener.get()).isZero();
            assertThat(good.get()).isEqualTo(1);
        } finally {
            container.stop(); producer.destroy();
        }
    }

    @Test
    void poisonEventIsRetriedThenPreservedInDltAndPartitionContinues() throws Exception {
        String broker = "127.0.0.1:19092",
                topic = "audit-" + UUID.randomUUID(),
                group = "audit-" + UUID.randomUUID();
        try (var admin = Admin.create(Map.of("bootstrap.servers", broker))) {
            admin.createTopics(
                            List.of(
                                    new NewTopic(topic, 1, (short) 1),
                                    new NewTopic(topic + ".DLT", 1, (short) 1)))
                    .all()
                    .get(20, TimeUnit.SECONDS);
        }
        var producer =
                new DefaultKafkaProducerFactory<String, Object>(
                        Map.of("bootstrap.servers", broker),
                        new StringSerializer(),
                        new org.springframework.kafka.support.serializer.JsonSerializer<>());
        var kafka = new KafkaTemplate<>(producer);
        var consumers =
                new DefaultKafkaConsumerFactory<String, Object>(
                        Map.of(
                                "bootstrap.servers",
                                broker,
                                "group.id",
                                group,
                                "auto.offset.reset",
                                "earliest",
                                "enable.auto.commit",
                                false),
                        new StringDeserializer(),
                        new org.springframework.kafka.support.serializer.JsonDeserializer<>(
                                Object.class, false));
        var metrics = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        var factory =
                new KafkaConfig()
                        .kafkaListenerContainerFactory(
                                consumers,
                                new com.eatzy.common.config.KafkaFailureConfiguration()
                                        .eatzyKafkaErrorHandler(kafka, metrics));
        var container = factory.createContainer(topic);
        AtomicInteger bad = new AtomicInteger(), good = new AtomicInteger();
        container.setupMessageListener(
                (MessageListener<String, Object>)
                        record -> {
                            if ("bad".equals(record.key())) {
                                bad.incrementAndGet();
                                throw new IllegalStateException("synthetic downstream outage");
                            }
                            good.incrementAndGet();
                        });
        try (var dlt =
                new KafkaConsumer<String, String>(
                        Map.of(
                                "bootstrap.servers",
                                broker,
                                "group.id",
                                group + "-dlt",
                                "auto.offset.reset",
                                "earliest"),
                        new StringDeserializer(),
                        new StringDeserializer())) {
            dlt.subscribe(List.of(topic + ".DLT"));
            container.start();
            kafka.send(topic, "bad", Map.of("id", 1)).get(10, TimeUnit.SECONDS);
            kafka.send(topic, "good", Map.of("id", 2)).get(10, TimeUnit.SECONDS);
            ConsumerRecord<String, String> recovered = null;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(40);
            while (System.nanoTime() < deadline && (recovered == null || good.get() != 1)) {
                for (var record : dlt.poll(Duration.ofMillis(300))) recovered = record;
            }
            assertThat(bad.get()).isEqualTo(5);
            assertThat(good.get()).isEqualTo(1);
            assertThat(recovered).isNotNull();
            assertThat(recovered.key()).isEqualTo("bad");
            assertThat(recovered.value()).contains("\"id\":1");
            assertThat(metrics.get("eatzy.kafka.delivery.failures").tag("topic", topic).counter().count()).isEqualTo(5);
            assertThat(metrics.get("eatzy.kafka.dlt.published").tag("topic", topic).counter().count()).isEqualTo(1);
            assertThat(metrics.find("eatzy.kafka.dlt.failures").counter()).isNull();
        } finally {
            container.stop();
            producer.destroy();
            metrics.close();
        }
    }
}
