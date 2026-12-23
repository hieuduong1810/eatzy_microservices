package com.eatzy.payment.service;

import com.eatzy.payment.domain.Wallet;
import com.eatzy.payment.repository.WalletRepository;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** A failed first-access insert must roll back before the caller retries its unique key. */
@Service
public class WalletProvisioner {
    private final WalletRepository wallets;

    public WalletProvisioner(WalletRepository wallets) { this.wallets = wallets; }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public Wallet getOrCreate(Long userId) {
        if (userId == null || userId <= 0) throw new IllegalArgumentException("Valid user ID is required");
        return wallets.findByUserId(userId).orElseGet(() -> wallets.saveAndFlush(
                Wallet.builder().userId(userId).balance(BigDecimal.ZERO).build()));
    }
}
