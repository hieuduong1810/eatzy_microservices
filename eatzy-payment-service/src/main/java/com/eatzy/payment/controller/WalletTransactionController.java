package com.eatzy.payment.controller;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.payment.domain.WalletTransaction;
import com.eatzy.payment.domain.enums.TransactionType;
import com.eatzy.payment.dto.response.ResWalletTransactionDTO;
import com.eatzy.payment.service.WalletTransactionService;
import com.turkraft.springfilter.boot.Filter;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1/wallet-transactions")
public class WalletTransactionController {

    private final WalletTransactionService walletTransactionService;

    public WalletTransactionController(WalletTransactionService walletTransactionService) {
        this.walletTransactionService = walletTransactionService;
    }

    @PreAuthorize("denyAll()")
    @PostMapping("/deposit")
    public ResponseEntity<ResWalletTransactionDTO> deposit(
            @RequestParam("walletId") Long walletId,
            @RequestParam("amount") BigDecimal amount,
            @RequestParam(value = "description", required = false) String description) throws IdInvalidException {
        return ResponseEntity
                .ok(walletTransactionService.depositToWallet(walletId, amount, description, TransactionType.DEPOSIT));
    }

    @PreAuthorize("denyAll()")
    @PostMapping("/withdraw")
    public ResponseEntity<ResWalletTransactionDTO> withdraw(
            @RequestParam("walletId") Long walletId,
            @RequestParam("amount") BigDecimal amount,
            @RequestParam(value = "description", required = false) String description) throws IdInvalidException {
        return ResponseEntity.ok(
                walletTransactionService.withdrawFromWallet(walletId, amount, description, TransactionType.WITHDRAWAL));
    }

    @PreAuthorize("hasAuthority('AREA_FINANCE')")
    @GetMapping
    public ResponseEntity<ResultPaginationDTO> getAllTransactions(
            @Filter Specification<WalletTransaction> spec, Pageable pageable,
            @RequestParam(required = false) String search) {
        return ResponseEntity
                .ok(walletTransactionService.searchTransactions(spec, pageable, search));
    }

    @PreAuthorize("@paymentAccess.canReadWallet(#walletId)")
    @GetMapping("/wallet/{walletId}")
    public ResponseEntity<ResultPaginationDTO> getTransactionsByWallet(
            @PathVariable Long walletId,
            @Filter Specification<WalletTransaction> spec, Pageable pageable) {
        return ResponseEntity
                .ok(walletTransactionService.getWalletTransactionsByWalletIdWithSpec(walletId, spec, pageable));
    }

    /**
     * Lấy danh sách giao dịch của current user.
     * Hỗ trợ phân trang: ?page=1&size=15&sort=createdAt,desc
     */
    @GetMapping("/my-transactions")
    public ResponseEntity<ResultPaginationDTO> getMyTransactions(@Filter Specification<WalletTransaction> spec, Pageable pageable,
            @RequestParam(required = false) String search, @RequestParam(required = false) Long transactionId)
            throws IdInvalidException {
        return ResponseEntity.ok(walletTransactionService.getMyTransactions(spec, pageable, search, transactionId));
    }
}
