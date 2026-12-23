package com.eatzy.restaurant.kafka;

import com.eatzy.common.event.ReviewRatingChange;
import com.eatzy.common.event.ReviewRatingProjection;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RestaurantRatingListener {
    private final ReviewRatingProjection projection;
    public RestaurantRatingListener(DataSource source) { projection = new ReviewRatingProjection(new JdbcTemplate(source)); }

    @KafkaListener(topics = "review_rating_topic", groupId = "restaurant-rating-group", properties = {
            "key.deserializer=org.apache.kafka.common.serialization.StringDeserializer",
            "value.deserializer=org.springframework.kafka.support.serializer.ErrorHandlingDeserializer",
            "spring.deserializer.value.delegate.class=org.springframework.kafka.support.serializer.JsonDeserializer",
            "spring.json.value.default.type=java.util.Map", "spring.json.use.type.headers=false",
            "spring.json.trusted.packages=java.util,java.lang", "auto.offset.reset=earliest"})
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void onRating(Map<String, Object> payload) {
        var change = ReviewRatingChange.from(payload);
        if ("restaurant".equals(change.target())) projection.apply(change);
    }
}
