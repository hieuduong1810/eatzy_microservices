package com.eatzy.payment.dto.response;

import java.math.BigDecimal;
import java.time.Instant;

/** All that the page of a top-up shows. The transfer details are left out once nobody should pay any more. */
public record ResTopUpDTO(
        Long id,
        /** WAITING_PAYMENT, PAID or EXPIRED. */
        String status,
        BigDecimal amount,
        Instant expiresAt,
        /** A transfer came in that is not of this amount; an admin looks at it. */
        boolean needsReview,
        ResBankTransferPaymentDTO.Transfer transfer) {}
