package com.eatzy.communication.tools;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DltReplayToolTest {
    @ParameterizedTest
    @ValueSource(strings = {"java.util.Map", "java.util.HashMap", "java.util.LinkedHashMap"})
    void replayedMapCanBeDecodedByTheProductionConsumer(String type) {
        var headers = new org.apache.kafka.common.header.internals.RecordHeaders();
        DltReplayTool.addTypeHeaders(headers, type);
        var decoder = new org.springframework.kafka.support.serializer.JsonDeserializer<Object>();
        decoder.configure(java.util.Map.of("spring.json.trusted.packages", "com.eatzy.common.event"), false);
        try {
            assertThat(decoder.deserialize("order-events", headers,
                    "{\"orderId\":42,\"data\":{\"status\":\"READY\"}}".getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                    .isInstanceOf(java.util.Map.class);
        } finally { decoder.close(); }
    }

    @Test void previewHashAlsoGuardsKeyAndHeaders() throws Exception {
        var first = new org.apache.kafka.clients.consumer.ConsumerRecord<byte[], byte[]>("order-events.DLT", 0, 1,
                new byte[] {1}, new byte[] {2});
        first.headers().add("event-id", new byte[] {3});
        var second = new org.apache.kafka.clients.consumer.ConsumerRecord<byte[], byte[]>("order-events.DLT", 0, 1,
                new byte[] {1}, new byte[] {2});
        second.headers().add("event-id", new byte[] {4});
        assertThat(DltReplayTool.sourceDigest(first)).isNotEqualTo(DltReplayTool.sourceDigest(second));
        var differentKey = new org.apache.kafka.clients.consumer.ConsumerRecord<byte[], byte[]>("order-events.DLT", 0, 1,
                new byte[] {0}, new byte[] {2});
        differentKey.headers().add("event-id", new byte[] {3});
        assertThat(DltReplayTool.sourceDigest(first)).isNotEqualTo(DltReplayTool.sourceDigest(differentKey));
    }
    DltReplayTool.Plan plan(String broker, String topic, boolean execute, String sourceHash, String payloadHash) {
        return new DltReplayTool.Plan(broker, topic, 0, 0L, execute, sourceHash, payloadHash, null, null);
    }
    @ParameterizedTest
    @ValueSource(strings = {"remote.example:9092", "127.0.0.1:9092,remote.example:9092", "http://localhost:9092",
            "localhost:80", "localhost:99999", "host.docker.internal:9092"})
    void cannotConnectToRemoteOrAmbiguousBroker(String broker) {
        assertThatThrownBy(() -> DltReplayTool.validate(plan(broker, "order-events.DLT", false, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @ParameterizedTest
    @ValueSource(strings = {"order-events", "arbitrary.DLT", "order-events.DLT.DLT"})
    void onlyKnownDltTopicsAreAccepted(String topic) {
        assertThatThrownBy(() -> DltReplayTool.validate(plan("127.0.0.1:9092", topic, false, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void executionRequiresTwoConcretePreviewHashes() {
        assertThatThrownBy(() -> DltReplayTool.validate(plan("127.0.0.1:9092", "order-events.DLT", true, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DltReplayTool.validate(plan("127.0.0.1:9092", "order-events.DLT", true, "a".repeat(64), "wrong")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatCode(() -> DltReplayTool.validate(plan("127.0.0.1:9092", "order-events.DLT", false, null, null)))
                .doesNotThrowAnyException();
    }
}
