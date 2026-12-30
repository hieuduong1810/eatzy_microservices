package com.eatzy.payment.dto.response;

import java.math.BigDecimal;
import java.time.Instant;

/** All that the payment page of an order shows. The transfer details are left out once nobody should pay any more. */
public record ResBankTransferPaymentDTO(
        Long orderId,
        String status,
        BigDecimal amount,
        Instant expiresAt,
        /** A transfer came in that is not what the order asks for; an admin looks at it. */
        boolean needsReview,
        Transfer transfer) {

    public record Transfer(String bankCode, String bankName, String accountNumber, String accountName,
            String content, String qrUrl) {}
}
