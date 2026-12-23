package com.eatzy.interaction.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.interaction.controller.ReviewStatisticsController;
import com.eatzy.interaction.domain.Review;
import com.eatzy.interaction.repository.ReviewRepository;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.time.Instant;
import java.util.*;

@SpringJUnitConfig(ScoringEventIntegrationTest.Config.class)
class ReviewStatisticsIntegrationTest {
    @Autowired ReviewRepository reviews;

    @BeforeEach
    void clean() {
        reviews.deleteAll();
    }

    void save(long order, long target, String name, int rating, String reply) {
        reviews.saveAndFlush(
                Review.builder()
                        .orderId(order)
                        .customerId(1L)
                        .reviewTarget("restaurant")
                        .targetId(target)
                        .targetName(name)
                        .rating(rating)
                        .reply(reply)
                        .createdAt(Instant.now())
                        .build());
    }

    @Test
    void groupedStatsUseStableIdEvenWhenRestaurantsShareAName() {
        save(1, 10, "Same name", 5, "Reply");
        save(2, 10, "Old name", 3, null);
        save(3, 11, "Same name", 1, null);
        var stats = new ReviewStatisticsController(reviews).statistics(10L, null, null);
        assertThat(stats.totalReviews()).isEqualTo(2);
        assertThat(stats.averageRating()).isEqualByComparingTo("4");
        assertThat(stats.repliedCount()).isOne();
        assertThat(stats.fiveStars()).isOne();
    }

    @Test
    void updatesAndDeletesAreReflectedWithoutIncrementalRatingEvents() {
        save(1, 10, "Name", 5, null);
        var review = reviews.findAll().get(0);
        review.setRating(1);
        reviews.saveAndFlush(review);
        assertThat(
                        new ReviewStatisticsController(reviews)
                                .statistics(10L, null, null)
                                .averageRating())
                .isEqualByComparingTo("1");
        reviews.deleteAll();
        assertThat(
                        new ReviewStatisticsController(reviews)
                                .statistics(10L, null, null)
                                .totalReviews())
                .isZero();
    }
}
