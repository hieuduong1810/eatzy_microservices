package com.eatzy.payment.service;

import com.eatzy.payment.domain.BankTransfer;
import com.eatzy.payment.domain.WalletTopUp;
import com.eatzy.payment.domain.WalletTopUp.Status;
import com.eatzy.payment.dto.response.ResTopUpDTO;
import com.eatzy.payment.repository.BankTransferRepository;
import com.eatzy.payment.repository.WalletTopUpRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Top-ups of a wallet by bank transfer. The money itself is booked by {@link BankTransferService}. */
@Service
public class WalletTopUpService {
    private static final BigDecimal LEAST = BigDecimal.valueOf(10_000);
    private static final BigDecimal MOST = BigDecimal.valueOf(100_000_000);
    /** A code that is asked for again is shown again, unless there is too little time left to pay it. */
    private static final long TIME_TO_PAY_SECONDS = 300;
    private static final int MAX_OPEN = 10;

    private final WalletTopUpRepository topUps;
    private final BankTransferRepository transfers;
    private final SepayIntentService sepay;

    public WalletTopUpService(WalletTopUpRepository topUps, BankTransferRepository transfers, SepayIntentService sepay) {
        this.topUps = topUps;
        this.transfers = transfers;
        this.sepay = sepay;
    }

    public ResTopUpDTO start(Long userId, BigDecimal amount) {
        BigDecimal whole = whole(amount);
        Instant now = Instant.now();
        List<WalletTopUp> open = topUps.findByUserIdAndStatusAndExpiresAtAfterOrderByIdDesc(userId, Status.WAITING_PAYMENT, now);
        for (WalletTopUp earlier : open) {
            if (earlier.getAmount().compareTo(whole) == 0 && earlier.getExpiresAt().isAfter(now.plusSeconds(TIME_TO_PAY_SECONDS))
                    && !needsReview(earlier)) return describe(earlier);
        }
        if (open.size() >= MAX_OPEN)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many open top-ups, please pay one of them or wait");
        WalletTopUp topUp = new WalletTopUp();
        topUp.setUserId(userId);
        topUp.setCode(sepay.newCode());
        topUp.setAmount(whole);
        topUp.setStatus(Status.WAITING_PAYMENT);
        topUp.setCreatedAt(now);
        topUp.setExpiresAt(sepay.expiry(now));
        return describe(topUps.saveAndFlush(topUp));
    }

    /** Only for the one who started it. */
    public ResTopUpDTO get(Long id, Long userId) {
        return describe(topUps.findById(id).filter(found -> found.getUserId().equals(userId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Top-up not found")));
    }

    private ResTopUpDTO describe(WalletTopUp topUp) {
        boolean isWaiting = topUp.getStatus() == Status.WAITING_PAYMENT;
        boolean isOver = isWaiting && !topUp.getExpiresAt().isAfter(Instant.now());
        return new ResTopUpDTO(topUp.getId(), isOver ? "EXPIRED" : topUp.getStatus().name(), topUp.getAmount(),
                topUp.getExpiresAt(), needsReview(topUp),
                isWaiting && !isOver ? sepay.describe(topUp.getCode(), topUp.getAmount()) : null);
    }

    private boolean needsReview(WalletTopUp topUp) {
        return transfers.existsByTopUpIdAndStatus(topUp.getId(), BankTransfer.Status.NEEDS_REVIEW);
    }

    private static BigDecimal whole(BigDecimal amount) {
        if (amount == null || amount.compareTo(LEAST) < 0 || amount.compareTo(MOST) > 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A top-up is from 10,000 to 100,000,000 VND");
        // Banks transfer whole VND only
        try { return amount.setScale(0, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException fraction) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid transfer amount"); }
    }
}
