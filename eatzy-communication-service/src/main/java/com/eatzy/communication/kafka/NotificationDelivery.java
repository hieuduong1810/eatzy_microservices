package com.eatzy.communication.kafka;

import org.apache.kafka.clients.consumer.ConsumerRecord;

final class NotificationDelivery {
    private NotificationDelivery() {}
    static String key(ConsumerRecord<?, ?> record) {
        var ids = record.headers().headers("event-id").iterator();
        if (ids.hasNext()) {
            var value = ids.next().value();
            if (ids.hasNext() || value == null || value.length > 150)
                throw new IllegalArgumentException("Invalid notification event ID");
            String id = new String(value, java.nio.charset.StandardCharsets.UTF_8);
            if (!id.matches("[A-Za-z0-9:._-]{1,150}"))
                throw new IllegalArgumentException("Invalid notification event ID");
            // Outbox retries may occupy different offsets. Retain this header during DLT replay.
            return "event:" + id;
        }
        // Kafka redelivery retains this coordinate, including after a consumer crash.
        return "kafka:" + record.topic() + ":" + record.partition() + ":" + record.offset();
    }
}
