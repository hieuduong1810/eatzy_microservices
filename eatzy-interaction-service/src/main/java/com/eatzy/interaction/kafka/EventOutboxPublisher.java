package com.eatzy.interaction.kafka;

import com.eatzy.common.outbox.OutboxPublishWindow;
import com.eatzy.interaction.repository.EventOutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Component
public class EventOutboxPublisher {
    private final EventOutboxRepository outbox;
    private final KafkaTemplate<String, Object> kafka;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final Supplier<OutboxPublishWindow> windows;
    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(EventOutboxPublisher.class);

    @Autowired
    public EventOutboxPublisher(
            EventOutboxRepository outbox,
            KafkaTemplate<String, Object> kafka,
            ObjectMapper json,
            PlatformTransactionManager manager) {
        this(outbox, kafka, json, manager, OutboxPublishWindow::start);
    }

    EventOutboxPublisher(
            EventOutboxRepository outbox,
            KafkaTemplate<String, Object> kafka,
            ObjectMapper json,
            PlatformTransactionManager manager,
            Supplier<OutboxPublishWindow> windows) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.json = json;
        this.tx = new TransactionTemplate(manager);
        this.tx.setTimeout(5);
        this.windows = windows;
    }

    @Scheduled(fixedDelayString = "${eatzy.outbox.delay-ms:1000}")
    public void publishDue() {
        var window = windows.get();
        for (var row : outbox.findDue(Instant.now(), PageRequest.of(0, 50))) {
            if (window.isExpired()) return;
            Instant now = Instant.now();
            if (!Integer.valueOf(1)
                    .equals(tx.execute(s -> outbox.claim(row.getId(), now, now.plusSeconds(30)))))
                continue;
            try {
                if (!row.getPayloadType().startsWith("com.eatzy.common.event.")
                        && !"java.util.Map".equals(row.getPayloadType()))
                    throw new IllegalStateException("Unsupported event type");
                Object event =
                        json.readValue(row.getPayload(), Class.forName(row.getPayloadType()));
                ProducerRecord<String, Object> record =
                        new ProducerRecord<>(row.getTopic(), row.getMessageKey(), event);
                record.headers()
                        .add(
                                "event-id",
                                ("interaction-outbox:" + row.getId())
                                        .getBytes(StandardCharsets.UTF_8));
                if (window.isExpired()) return;
                var sent = kafka.send(record);
                // send() itself has its separate producer max.block.ms limit. Recompute the
                // remaining await allowance after it returns; never add another full five seconds.
                sent.get(window.kafkaWaitNanos(), TimeUnit.NANOSECONDS);
                tx.executeWithoutResult(s -> outbox.acknowledge(row.getId(), Instant.now()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.warn(
                        "interaction outbox delivery pending: eventId={}, attempt={}, cause={}",
                        row.getId(),
                        row.getAttempts() + 1,
                        e.getClass().getSimpleName());
                // Preserve fail-fast behavior. Due-time ordering prevents expired retry rows
                // from repeatedly jumping ahead of work that has waited longer.
                return;
            }
        }
    }
}
