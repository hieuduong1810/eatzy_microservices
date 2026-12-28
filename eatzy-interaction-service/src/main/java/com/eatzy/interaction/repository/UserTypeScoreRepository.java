package com.eatzy.interaction.repository;

import com.eatzy.interaction.domain.UserTypeScore;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserTypeScoreRepository extends JpaRepository<UserTypeScore, Long> {
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value = "INSERT INTO user_type_scores (user_id, restaurant_type_id, score, last_updated) VALUES (:userId, :targetId, :points, CURRENT_TIMESTAMP) ON DUPLICATE KEY UPDATE score = " + com.eatzy.interaction.service.ScoreDecay.SQL + " + VALUES(score), last_updated = CURRENT_TIMESTAMP", nativeQuery = true)
    void increment(Long userId, Long targetId, int points);
    Optional<UserTypeScore> findByUserIdAndRestaurantTypeId(Long userId, Long restaurantTypeId);
    List<UserTypeScore> findByUserIdOrderByScoreDesc(Long userId, Pageable pageable);
    
    List<UserTypeScore> findByUserIdAndRestaurantTypeIdIn(Long userId, List<Long> typeIds);
}
