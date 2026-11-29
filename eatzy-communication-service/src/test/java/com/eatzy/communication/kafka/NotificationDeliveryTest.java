package com.eatzy.communication.kafka;

import static org.assertj.core.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

class NotificationDeliveryTest {
    ConsumerRecord<String, Object> record(String topic, long offset, String id) {
        var record = new ConsumerRecord<String, Object>(topic, 0, offset, "key", "payload");
        if (id != null) record.headers().add("event-id", id.getBytes(StandardCharsets.UTF_8));
        return record;
    }
    @Test
    void producerRetryAndDltReplayRetainTheSameIdentity() {
        var original = record("order-events", 7, "order-outbox:42");
        assertThat(NotificationDelivery.key(record("order-events", 8, "order-outbox:42")))
                .isEqualTo(NotificationDelivery.key(original));
        assertThat(NotificationDelivery.key(record("order-events.DLT", 1, "order-outbox:42")))
                .isEqualTo(NotificationDelivery.key(original));
        assertThat(NotificationDelivery.key(record("user-events", 7, "auth-outbox:42")))
                .isNotEqualTo(NotificationDelivery.key(original));
    }
    @Test
    void legacyRedeliveryUsesTopicPartitionAndOffset() {
        assertThat(NotificationDelivery.key(record("orders", 42, null))).isEqualTo("kafka:orders:0:42");
        assertThat(NotificationDelivery.key(record("orders", 43, null))).isNotEqualTo("kafka:orders:0:42");
    }
    @Test
    void malformedOrAmbiguousIdsFailClosed() {
        assertThatThrownBy(() -> NotificationDelivery.key(record("orders", 1, "bad\nheader")))
                .isInstanceOf(IllegalArgumentException.class);
        var duplicate = record("orders", 1, "one");
        duplicate.headers().add("event-id", "two".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> NotificationDelivery.key(duplicate)).isInstanceOf(IllegalArgumentException.class);
    }
}
