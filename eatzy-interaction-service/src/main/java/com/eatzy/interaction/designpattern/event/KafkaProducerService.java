package com.eatzy.interaction.designpattern.event;

import com.eatzy.interaction.kafka.DurableEvents;
import org.springframework.stereotype.Service;

import com.eatzy.interaction.dto.request.ScoringEventDTO;

import java.util.HashMap;
import java.util.Map;

@Service
public class KafkaProducerService {

    private final DurableEvents kafkaTemplate;

    public KafkaProducerService(DurableEvents kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publishReviewRatingEvent(com.eatzy.interaction.domain.Review review, boolean deleted) {
        // Historical rows without a stable target require explicit reconciliation, never name guessing.
        if (review.getTargetId() == null) return;
        if (review.getVersion() == null) throw new IllegalStateException("Flush review before publishing rating");
        Map<String, Object> event = new HashMap<>();
        event.put("reviewId", review.getId());
        event.put("target", review.getReviewTarget());
        event.put("targetId", review.getTargetId());
        event.put("revision", deleted ? Math.addExact(review.getVersion(), 1L) : review.getVersion());
        event.put("rating", deleted ? null : review.getRating());
        event.put("deleted", deleted);

        kafkaTemplate.append("review_rating_topic", review.getReviewTarget() + ":" + review.getTargetId(), event);
    }


    public void publishReviewScoreEvent(ScoringEventDTO event, Integer rating) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("action", "RATED");
        payload.put("userId", event.getUserId());
        payload.put("restaurantId", event.getRestaurantId());
        payload.put("restaurantTypeIds", event.getRestaurantTypeIds());
        payload.put("rating", rating);
        kafkaTemplate.append("review_score_topic", null, payload);
    }
}
