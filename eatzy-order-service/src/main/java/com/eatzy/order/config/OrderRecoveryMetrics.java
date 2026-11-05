package com.eatzy.order.config;

import com.eatzy.order.repository.OrderOperationRepository;
import com.eatzy.order.repository.OrderOutboxRepository;
import com.eatzy.order.repository.OrderRepository;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class OrderRecoveryMetrics {
    public OrderRecoveryMetrics(
            OrderOperationRepository commands,
            OrderOutboxRepository outbox,
            OrderRepository orders,
            MeterRegistry registry) {
        Gauge.builder(
                        "eatzy.saga.pending",
                        commands,
                        r -> r.countByStateIn(List.of("READY", "PROCESSING", "WAITING")))
                .description("Durable order commands awaiting completion")
                .register(registry);
        Gauge.builder("eatzy.saga.review", orders, r -> r.countByWorkflowStatus("REQUIRES_REVIEW"))
                .description("Orders requiring operator reconciliation")
                .register(registry);
        Gauge.builder("eatzy.outbox.pending", outbox, r -> r.countByPublishedFalse())
                .description("Committed order events awaiting broker acknowledgment")
                .register(registry);
    }
}
