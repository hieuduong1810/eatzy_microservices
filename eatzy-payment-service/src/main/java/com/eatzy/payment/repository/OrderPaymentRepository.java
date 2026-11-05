package com.eatzy.payment.repository;

import com.eatzy.payment.domain.OrderPayment;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderPaymentRepository extends JpaRepository<OrderPayment, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from OrderPayment p where p.orderId = :id")
    Optional<OrderPayment> findLockedByOrderId(@Param("id") Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from OrderPayment p where p.providerReference = :reference")
    Optional<OrderPayment> findLockedByProviderReference(@Param("reference") String reference);
}
