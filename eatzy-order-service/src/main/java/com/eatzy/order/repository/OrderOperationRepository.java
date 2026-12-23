package com.eatzy.order.repository;

import com.eatzy.order.domain.OrderOperation;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface OrderOperationRepository extends JpaRepository<OrderOperation, String> {
    long countByStateIn(List<String> states);

    @Query(
            "select o.id from OrderOperation o where o.state in ('READY','PROCESSING','WAITING')"
                + " and o.nextAttemptAt <= :now order by o.nextAttemptAt, o.id")
    List<String> findDue(Instant now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrderOperation o where o.id = :id")
    Optional<OrderOperation> findForUpdate(String id);
}
