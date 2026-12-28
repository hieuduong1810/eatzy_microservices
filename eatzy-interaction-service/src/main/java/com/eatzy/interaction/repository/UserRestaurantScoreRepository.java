package com.eatzy.interaction.repository;

import com.eatzy.interaction.domain.UserRestaurantScore;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRestaurantScoreRepository extends JpaRepository<UserRestaurantScore, Long> {
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value = "INSERT INTO user_restaurant_scores (user_id, restaurant_id, score, last_updated) VALUES (:userId, :targetId, :points, CURRENT_TIMESTAMP) ON DUPLICATE KEY UPDATE score = " + com.eatzy.interaction.service.ScoreDecay.SQL + " + VALUES(score), last_updated = CURRENT_TIMESTAMP", nativeQuery = true)
    void increment(Long userId, Long targetId, int points);
    Optional<UserRestaurantScore> findByUserIdAndRestaurantId(Long userId, Long restaurantId);
    List<UserRestaurantScore> findByUserIdOrderByScoreDesc(Long userId, Pageable pageable);
    
    List<UserRestaurantScore> findByUserIdAndRestaurantIdIn(Long userId, List<Long> restaurantIds);
}
