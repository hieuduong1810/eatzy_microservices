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
        var factory =
                new KafkaConfig()
                        .kafkaListenerContainerFactory(
                                consumers,
                                new com.eatzy.common.config.KafkaFailureConfiguration()
                                        .eatzyKafkaErrorHandler(kafka));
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
        } finally {
            container.stop();
            producer.destroy();
        }
    }
}
