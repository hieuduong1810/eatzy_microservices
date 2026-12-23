package com.eatzy.order.repository;

import com.eatzy.order.domain.OrderOutboxEvent;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;

import java.time.Instant;
import java.util.List;

public interface OrderOutboxRepository extends JpaRepository<OrderOutboxEvent, Long> {
    long countByPublishedFalse();

    @Query(
            "select o from OrderOutboxEvent o where o.published = false and o.nextAttemptAt <= :now"
                    + " order by o.nextAttemptAt, o.id")
    @QueryHints(
            @jakarta.persistence.QueryHint(
                    name = "jakarta.persistence.query.timeout",
                    value = "5000"))
    List<OrderOutboxEvent> findDue(Instant now, Pageable pageable);

    @Modifying
    @Query(
            "update OrderOutboxEvent o set o.nextAttemptAt = :lease, o.attempts = o.attempts + 1"
                    + " where o.id = :id and o.published = false and o.nextAttemptAt <= :now")
    int claim(Long id, Instant now, Instant lease);

    @Modifying
    @Query(
            "update OrderOutboxEvent o set o.published = true, o.publishedAt = :now where o.id ="
                    + " :id")
    int acknowledge(Long id, Instant now);
}
