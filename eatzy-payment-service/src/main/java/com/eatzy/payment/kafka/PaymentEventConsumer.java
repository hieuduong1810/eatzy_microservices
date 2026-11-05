package com.eatzy.payment.kafka;

import com.eatzy.payment.domain.SettlementReview;
import com.eatzy.payment.repository.OrderPaymentRepository;
import com.eatzy.payment.repository.SettlementReviewRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.dao.DataIntegrityViolationException;

/** Financial effects are exclusively applied by the idempotent Saga participant. */
@Component
public class PaymentEventConsumer {
    private final ObjectMapper json;
    private final OrderPaymentRepository payments;
    private final SettlementReviewRepository reviews;
    public PaymentEventConsumer(ObjectMapper json, OrderPaymentRepository payments, SettlementReviewRepository reviews) {
        this.json = json; this.payments = payments; this.reviews = reviews;
    }

    @KafkaListener(topics = "order-events", groupId = "payment-group")
    public void consumeOrderEvents(String recordJson) throws com.fasterxml.jackson.core.JsonProcessingException {
        var event = json.readTree(recordJson);
        if (!event.has("driverNetEarning") || !event.has("restaurantNetEarning")) return;
        if (!event.path("orderId").canConvertToLong() || event.path("orderId").asLong() <= 0)
            throw new IllegalArgumentException("Delivered event requires a valid order ID");
        Long orderId = event.get("orderId").asLong();
        if (payments.findById(orderId).map(p -> p.isSettled()).orElse(false)) return;
        // Historic events cannot prove capture or safe payout. Keep a durable reconciliation record.
        if (reviews.existsById(orderId)) return;
        SettlementReview review = new SettlementReview();
        review.setOrderId(orderId); review.setEventJson(recordJson);
        try { reviews.saveAndFlush(review); }
        catch (DataIntegrityViolationException race) { if (!reviews.existsById(orderId)) throw race; }
    }
}
