package com.eatzy.payment.repository;

import com.eatzy.payment.domain.WalletTopUp;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WalletTopUpRepository extends JpaRepository<WalletTopUp, Long> {
    List<WalletTopUp> findByUserIdAndStatusAndExpiresAtAfterOrderByIdDesc(Long userId, WalletTopUp.Status status, Instant time);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from WalletTopUp t where t.code = :code")
    Optional<WalletTopUp> findLockedByCode(@Param("code") String code);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from WalletTopUp t where t.id = :id")
    Optional<WalletTopUp> findLockedById(@Param("id") Long id);
}
