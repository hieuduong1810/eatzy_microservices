package com.eatzy.payment.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.eatzy.payment.domain.Wallet;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;

@Repository
public interface WalletRepository extends JpaRepository<Wallet, Long> {
    Optional<Wallet> findByUserId(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Wallet w where w.userId in :userIds order by w.id")
    List<Wallet> lockByUserIds(@Param("userIds") List<Long> userIds);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE Wallet w SET w.balance = w.balance + :amount WHERE w.id = :walletId")
    int creditBalance(@Param("walletId") Long walletId, @Param("amount") java.math.BigDecimal amount);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE Wallet w SET w.balance = w.balance - :amount WHERE w.id = :walletId AND w.balance >= :amount")
    int debitBalance(@Param("walletId") Long walletId, @Param("amount") java.math.BigDecimal amount);

    /**
     * Find user IDs from the given list that have wallet balance > 0.
     * Matches eatzy_backend: balance > 0 check in driver assignment.
     */
    @Query("SELECT w.userId FROM Wallet w WHERE w.userId IN :userIds AND w.balance > 0")
    List<Long> findUserIdsWithPositiveBalance(@Param("userIds") List<Long> userIds);
}
