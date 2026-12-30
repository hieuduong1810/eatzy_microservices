package com.eatzy.payment.repository;

import com.eatzy.payment.domain.BankTransfer;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BankTransferRepository extends JpaRepository<BankTransfer, Long> {
    boolean existsByFingerprint(String fingerprint);
    boolean existsByOrderIdAndStatus(Long orderId, BankTransfer.Status status);
    boolean existsByTopUpIdAndStatus(Long topUpId, BankTransfer.Status status);
    Page<BankTransfer> findByStatus(BankTransfer.Status status, Pageable pageable);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from BankTransfer t where t.id = :id")
    Optional<BankTransfer> findLockedById(@Param("id") Long id);
}
