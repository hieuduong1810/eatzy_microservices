package com.eatzy.payment.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.payment.domain.Wallet;
import com.eatzy.payment.dto.response.ResWalletDTO;
import com.eatzy.payment.repository.WalletRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class WalletService {
    private final WalletRepository walletRepository;
    private final EntityManager entityManager;
    private final WalletProvisioner provisioner;

    public WalletService(WalletRepository walletRepository, EntityManager entityManager, WalletProvisioner provisioner) {
        this.walletRepository = walletRepository;
        this.entityManager = entityManager;
        this.provisioner = provisioner;
    }

    public Wallet getWalletById(Long id) {
        return walletRepository.findById(id).orElse(null);
    }

    public Wallet getWalletByUserId(Long userId) {
        return walletRepository.findByUserId(userId).orElse(null);
    }

    @Transactional(rollbackFor = Exception.class)
    public Wallet createWallet(Long userId) throws IdInvalidException {
        if (walletRepository.findByUserId(userId).isPresent()) {
            throw new IdInvalidException("Wallet already exists for user ID: " + userId);
        }

        Wallet wallet = Wallet.builder()
                .userId(userId)
                .balance(BigDecimal.ZERO)
                .build();
        return walletRepository.save(wallet);
    }

    @Transactional(rollbackFor = Exception.class)
    public void addBalance(Long walletId, BigDecimal amount) throws IdInvalidException {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IdInvalidException("Amount to add must be greater than 0");
        }

        Wallet wallet = getWalletById(walletId);
        if (wallet == null) {
            throw new IdInvalidException("Wallet not found with id: " + walletId);
        }

        if (walletRepository.creditBalance(walletId, amount) != 1) {
            throw new IdInvalidException("Wallet not found with id: " + walletId);
        }
        // Bulk updates bypass the persistence context. Refresh so callers record the actual balance.
        entityManager.refresh(wallet);
    }

    @Transactional(rollbackFor = Exception.class)
    public void subtractBalance(Long walletId, BigDecimal amount) throws IdInvalidException {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IdInvalidException("Amount to subtract must be greater than 0");
        }

        Wallet wallet = getWalletById(walletId);
        if (wallet == null) {
            throw new IdInvalidException("Wallet not found with id: " + walletId);
        }

        // The condition and debit execute together, including when concurrent requests share a wallet.
        if (walletRepository.debitBalance(walletId, amount) != 1) {
            throw new IdInvalidException("Insufficient balance");
        }
        entityManager.refresh(wallet);
    }

    /**
     * Lấy wallet của current user (dựa vào userId từ JWT)
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResWalletDTO getMyWallet() throws IdInvalidException {
        Long userId = SecurityUtils.getCurrentUserId();
        Wallet wallet = walletRepository.findByUserId(userId).orElse(null);
        if (wallet == null) {
            // Auto-create wallet nếu chưa có
            try {
                wallet = provisioner.getOrCreate(userId);
            } catch (org.springframework.dao.DataIntegrityViolationException concurrentInsert) {
                // The losing insert has finished rolling back. A fresh transaction sees the winner.
                wallet = provisioner.getOrCreate(userId);
            }
        }
        return convertToDTO(wallet);
    }

    private ResWalletDTO convertToDTO(Wallet wallet) {
        return ResWalletDTO.builder()
                .id(wallet.getId())
                .userId(wallet.getUserId())
                .balance(wallet.getBalance())
                .build();
    }
}
