package com.eatzy.interaction.repository;

import com.eatzy.interaction.domain.Review;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReviewRepository
        extends JpaRepository<Review, Long>, JpaSpecificationExecutor<Review> {
    interface RatingCount {
        Integer getRating();

        Long getTotal();

        Long getReplied();
    }

    @org.springframework.data.jpa.repository.Query(
            "select r.rating as rating,count(r) as total,sum(case when r.reply is not null and"
                + " length(trim(r.reply))>0 then 1 else 0 end) as replied from Review r where"
                + " lower(r.reviewTarget)=:target and r.targetId=:id and r.createdAt between :start"
                + " and :end group by r.rating")
    List<RatingCount> statistics(
            String target, Long id, java.time.Instant start, java.time.Instant end);

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    org.springframework.data.domain.Page<Review> findByReviewTargetIgnoreCaseAndTargetId(
            String reviewTarget, Long targetId, org.springframework.data.domain.Pageable pageable);

    List<Review> findByCustomerId(
            Long customerId, org.springframework.data.domain.Pageable pageable);

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    org.springframework.data.domain.Page<Review> findPageByCustomerId(
            Long customerId, org.springframework.data.domain.Pageable pageable);

    List<Review> findByOrderId(Long orderId, org.springframework.data.domain.Pageable pageable);

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    org.springframework.data.domain.Page<Review> findPageByOrderId(
            Long orderId, org.springframework.data.domain.Pageable pageable);

    List<Review> findByOrderIdAndReviewTarget(Long orderId, String reviewTarget);

    List<Review> findByReviewTargetAndTargetName(
            String reviewTarget,
            String targetName,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    org.springframework.data.domain.Page<Review> findPageByReviewTargetAndTargetName(
            String reviewTarget,
            String targetName,
            org.springframework.data.domain.Pageable pageable);

    List<Review> findByRestaurantIdOrderByCreatedAtDesc(Long restaurantId);

    // Report queries
    List<Review> findByReviewTargetAndTargetNameOrderByCreatedAtDesc(
            String reviewTarget, String targetName);

    Long countByReviewTargetAndTargetNameAndRating(
            String reviewTarget, String targetName, Integer rating);

    Long countByReviewTargetAndTargetNameAndReplyIsNotNull(String reviewTarget, String targetName);
}
