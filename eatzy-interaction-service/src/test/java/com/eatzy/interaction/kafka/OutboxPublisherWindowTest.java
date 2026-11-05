package com.eatzy.interaction.kafka;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.outbox.OutboxPublishWindow;
import com.eatzy.interaction.domain.EventOutbox;
import com.eatzy.interaction.repository.EventOutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.*;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

class OutboxPublisherWindowTest {
    final EventOutboxRepository rows = mock(EventOutboxRepository.class);
    final KafkaTemplate<String, Object> kafka = mock(KafkaTemplate.class);
    final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    final AtomicLong clock = new AtomicLong();
    EventOutboxPublisher publisher;

    EventOutbox row(long id) {
        var row = new EventOutbox();
        row.setId(id);
        row.setTopic("synthetic");
        row.setMessageKey("key");
        row.setPayloadType("java.util.Map");
        row.setPayload("{\"value\":1}");
        return row;
    }

    @BeforeEach
    void setup() {
        var window =
                new OutboxPublishWindow(Duration.ofSeconds(10), Duration.ofSeconds(5), clock::get);
        publisher =
                new EventOutboxPublisher(rows, kafka, new ObjectMapper(), manager, () -> window);
        when(manager.getTransaction(any())).thenAnswer(c -> mock(TransactionStatus.class));
        when(rows.findDue(any(Instant.class), any(Pageable.class))).thenReturn(List.of(row(1)));
        when(rows.claim(anyLong(), any(Instant.class), any(Instant.class))).thenReturn(1);
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
    }

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    @Test
    void successRetainsStableHeaderAndAcknowledgesOnlyAfterSend() {
        publisher.publishDue();
        var record = ArgumentCaptor.forClass(ProducerRecord.class);
        var sequence = inOrder(rows, kafka);
        sequence.verify(rows).findDue(any(), any());
        sequence.verify(rows).claim(eq(1L), any(), any());
        sequence.verify(kafka).send(record.capture());
        sequence.verify(rows).acknowledge(eq(1L), any());
        assertThat(
                        new String(
                                record.getValue().headers().lastHeader("event-id").value(),
                                StandardCharsets.UTF_8))
                .isEqualTo("interaction-outbox:1");
    }

    @Test
    void losingClaimCannotSendOrAcknowledge() {
        when(rows.claim(anyLong(), any(), any())).thenReturn(0);
        publisher.publishDue();
        verifyNoInteractions(kafka);
        verify(rows, never()).acknowledge(anyLong(), any());
    }

    @Test
    void failedSendDoesNotAcknowledgeOrContinueTheBatch() {
        when(rows.findDue(any(), any())).thenReturn(List.of(row(1), row(2)));
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(
                        CompletableFuture.failedFuture(
                                new IllegalStateException("synthetic failure")));
        publisher.publishDue();
        verify(rows, never()).acknowledge(anyLong(), any());
        verify(rows, never()).claim(eq(2L), any(), any());
    }

    @Test
    void interruptionRestoresTheThreadFlagAndLeavesTheLeaseForRecovery() throws Exception {
        CompletableFuture<SendResult<String, Object>> future = mock(CompletableFuture.class);
        when(future.get(anyLong(), eq(TimeUnit.NANOSECONDS)))
                .thenThrow(new InterruptedException("synthetic stop"));
        when(kafka.send(any(ProducerRecord.class))).thenReturn(future);
        publisher.publishDue();
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        verify(rows, never()).acknowledge(anyLong(), any());
    }

    @Test
    void anExpiredWindowDoesNotClaimMoreRows() {
        clock.set(TimeUnit.SECONDS.toNanos(10));
        publisher.publishDue();
        verify(rows, never()).claim(anyLong(), any(), any());
        verifyNoInteractions(kafka);
    }

    @Test
    void totalWindowStopsTheNextClaimEvenWhenEverySendSucceeds() {
        when(rows.findDue(any(), any())).thenReturn(List.of(row(1), row(2)));
        when(rows.acknowledge(eq(1L), any()))
                .thenAnswer(
                        c -> {
                            clock.set(TimeUnit.SECONDS.toNanos(10));
                            return 1;
                        });
        publisher.publishDue();
        verify(rows).acknowledge(eq(1L), any());
        verify(rows, never()).claim(eq(2L), any(), any());
    }

    @Test
    void producerBlockingConsumesTheRemainingFutureWaitAllowance() throws Exception {
        CompletableFuture<SendResult<String, Object>> future = mock(CompletableFuture.class);
        when(kafka.send(any(ProducerRecord.class)))
                .thenAnswer(
                        c -> {
                            clock.set(TimeUnit.SECONDS.toNanos(9));
                            return future;
                        });
        publisher.publishDue();
        verify(future).get(TimeUnit.SECONDS.toNanos(1), TimeUnit.NANOSECONDS);
    }

    @Test
    void claimAndAckTransactionsHaveTimeoutsShorterThanTheLease() {
        publisher.publishDue();
        var definitions = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(manager, times(2)).getTransaction(definitions.capture());
        assertThat(definitions.getAllValues())
                .allSatisfy(d -> assertThat(d.getTimeout()).isEqualTo(5));
    }

    @Test
    void malformedPayloadRemainsPendingWithoutAcknowledgement() {
        var poison = row(1);
        poison.setPayload("invalid JSON");
        when(rows.findDue(any(), any())).thenReturn(List.of(poison));
        publisher.publishDue();
        verifyNoInteractions(kafka);
        verify(rows, never()).acknowledge(anyLong(), any());
    }
}
