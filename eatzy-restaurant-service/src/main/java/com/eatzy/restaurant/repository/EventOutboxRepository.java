package com.eatzy.restaurant.repository;

import com.eatzy.restaurant.domain.EventOutbox;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;

import java.time.Instant;
import java.util.List;

public interface EventOutboxRepository extends JpaRepository<EventOutbox, Long> {
    long countByPublishedFalse();

    @Query(
            "select o from EventOutbox o where o.published = false and o.nextAttemptAt <= :now"
                    + " order by o.nextAttemptAt, o.id")
    @QueryHints(
            @jakarta.persistence.QueryHint(
                    name = "jakarta.persistence.query.timeout",
                    value = "5000"))
    List<EventOutbox> findDue(Instant now, Pageable pageable);

    @Modifying
    @Query(
            "update EventOutbox o set o.nextAttemptAt = :lease, o.attempts = o.attempts + 1 where"
                    + " o.id = :id and o.published = false and o.nextAttemptAt <= :now")
    int claim(Long id, Instant now, Instant lease);

    @Modifying
    @Query("update EventOutbox o set o.published = true, o.publishedAt = :now where o.id = :id")
    int acknowledge(Long id, Instant now);
}
