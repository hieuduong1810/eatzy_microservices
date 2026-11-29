package com.eatzy.common.config;

import static org.assertj.core.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.jupiter.api.Test;

class KafkaValueSerializerTest {
    @Test
    void bootAutoConfigurationActuallyAppliesTheSerializerCustomizer() {
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withConfiguration(org.springframework.boot.autoconfigure.AutoConfigurations.of(
                        org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration.class))
                .withUserConfiguration(KafkaFailureConfiguration.class)
                .withPropertyValues("spring.kafka.admin.auto-create=false", "spring.kafka.bootstrap-servers=127.0.0.1:19092")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var factory = context.getBean(org.springframework.kafka.core.DefaultKafkaProducerFactory.class);
                    assertThat(factory.getValueSerializer()).isInstanceOf(
                            org.springframework.kafka.support.serializer.DelegatingByTypeSerializer.class);
                });
    }

    @Test
    void rawDltBytesStayIdenticalWhileNormalEventsKeepJsonAndTypeHeaders() {
        try (var serializer = KafkaFailureConfiguration.valueSerializer()) {
            serializer.configure(Map.of(), false);
            byte[] raw = "{broken-json".getBytes(StandardCharsets.UTF_8);
            var rawHeaders = new RecordHeaders();
            assertThat(serializer.serialize("events.DLT", rawHeaders, raw)).isEqualTo(raw);
            assertThat(rawHeaders.lastHeader("__TypeId__")).isNull();
            var eventHeaders = new RecordHeaders();
            var event = serializer.serialize("events", eventHeaders, Map.of("id", 42));
            assertThat(new String(event, StandardCharsets.UTF_8)).isEqualTo("{\"id\":42}");
            assertThat(eventHeaders.lastHeader("__TypeId__")).isNotNull();
            assertThat(serializer.serialize("events", (Object) null)).isNull();
        }
    }
}
