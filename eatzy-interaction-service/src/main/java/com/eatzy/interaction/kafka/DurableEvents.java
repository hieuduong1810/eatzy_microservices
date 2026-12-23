package com.eatzy.interaction.kafka;

import com.eatzy.interaction.domain.EventOutbox;
import com.eatzy.interaction.repository.EventOutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** Appends in the caller's local transaction. Kafka is contacted only by the leased relay. */
@Service
public class DurableEvents {
    private final EventOutboxRepository rows;
    private final ObjectMapper json;

    public DurableEvents(EventOutboxRepository rows, ObjectMapper json) {
        this.rows = rows;
        this.json = json;
    }

    @Transactional
    public void append(String topic, String key, Object value) {
        if (value instanceof Map<?, ?> map) {
            var copy = new LinkedHashMap<Object, Object>(map);
            copy.putIfAbsent("eventId", UUID.randomUUID().toString());
            value = copy;
        }
        try {
            var row = new EventOutbox();
            row.setTopic(topic);
            row.setMessageKey(key);
            row.setPayloadType(value instanceof Map ? "java.util.Map" : value.getClass().getName());
            row.setPayload(json.writeValueAsString(value));
            rows.save(row);
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException("Cannot persist event", failure);
        }
    }
}
