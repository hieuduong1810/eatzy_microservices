package com.eatzy.payment.dto.response;

import com.eatzy.payment.domain.enums.TransactionType;
import java.math.BigDecimal;
import java.time.Instant;

/** Scalar read model, safe after the repository transaction ends. */
public record WalletTransactionRow(Long id, Long walletId, Long walletUserId, Long orderId,
        BigDecimal amount, BigDecimal balanceAfter, TransactionType transactionType,
        String description, String status, Instant createdAt, Instant transactionDate) {}
