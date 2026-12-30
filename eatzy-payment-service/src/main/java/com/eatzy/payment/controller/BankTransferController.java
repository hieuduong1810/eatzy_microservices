package com.eatzy.payment.controller;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.payment.domain.BankTransfer;
import com.eatzy.payment.dto.response.ResBankTransferPaymentDTO;
import com.eatzy.payment.dto.response.ResTopUpDTO;
import com.eatzy.payment.service.BankTransferService;
import com.eatzy.payment.service.WalletTopUpService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Bank transfers: the QR of an order or a top-up, the webhook of SePay, and what an admin has to look at. */
@RestController
@RequestMapping("/api/v1/payment/sepay")
public class BankTransferController {
    private final BankTransferService transfers;
    private final WalletTopUpService topUps;

    public BankTransferController(BankTransferService transfers, WalletTopUpService topUps) {
        this.transfers = transfers;
        this.topUps = topUps;
    }

    /** A text, as SePay counts only this very answer as success and objects are wrapped in the envelope of the API. */
    @PostMapping("/webhook")
    public ResponseEntity<String> webhook(@RequestBody byte[] body,
            @RequestHeader(name = "X-SePay-Signature", required = false) String signature,
            @RequestHeader(name = "X-SePay-Timestamp", required = false) String timestamp) {
        transfers.receiveWebhook(body, signature, timestamp);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body("{\"success\":true}");
    }

    @GetMapping("/orders/{orderId}")
    public ResponseEntity<ResBankTransferPaymentDTO> payment(@PathVariable("orderId") Long orderId) throws IdInvalidException {
        return ResponseEntity.ok(transfers.describe(orderId, currentUser()));
    }

    public record TopUp(BigDecimal amount) {}

    /** For the wallet of whoever asks. */
    @PostMapping("/top-ups")
    public ResponseEntity<ResTopUpDTO> startTopUp(@RequestBody TopUp wanted) throws IdInvalidException {
        return ResponseEntity.ok(topUps.start(currentUser(), wanted.amount()));
    }

    @GetMapping("/top-ups/{id}")
    public ResponseEntity<ResTopUpDTO> topUp(@PathVariable("id") Long id) throws IdInvalidException {
        return ResponseEntity.ok(topUps.get(id, currentUser()));
    }

    private static Long currentUser() throws IdInvalidException {
        Long user = SecurityUtils.getCurrentUserId();
        if (user == null) throw new IdInvalidException("Authenticated account required");
        return user;
    }

    public record Row(Long id, BigDecimal amount, String content, String paymentCode, String referenceCode, Long orderId, Long topUpId,
            BankTransfer.Status status, String note, Instant transferredAt, Instant receivedAt, Instant resolvedAt) {
        static Row of(BankTransfer t) {
            return new Row(t.getId(), t.getAmount(), t.getContent(), t.getPaymentCode(), t.getReferenceCode(), t.getOrderId(),
                    t.getTopUpId(), t.getStatus(), t.getNote(), t.getTransferredAt(), t.getReceivedAt(), t.getResolvedAt());
        }
    }
    public record Rows(List<Row> items, long total, int page, int size) {}
    public record Decision(boolean toWallet, String note) {}

    @PreAuthorize("hasAuthority('AREA_FINANCE')")
    @GetMapping("/transfers")
    public ResponseEntity<Rows> list(@RequestParam(name = "status", required = false) BankTransfer.Status status,
            @RequestParam(name = "page", defaultValue = "1") int page, @RequestParam(name = "size", defaultValue = "20") int size) {
        if (page < 1 || size < 1 || size > 100) throw new IllegalArgumentException("page starts at 1 and size is 1..100");
        var found = transfers.list(status, PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "id")));
        return ResponseEntity.ok(new Rows(found.map(Row::of).getContent(), found.getTotalElements(), page, size));
    }

    @PreAuthorize("hasAuthority('AREA_FINANCE')")
    @PostMapping("/transfers/{id}/resolve")
    public ResponseEntity<Row> resolve(@PathVariable("id") Long id, @RequestBody Decision decision) {
        return ResponseEntity.ok(Row.of(transfers.resolve(id, decision.toWallet(), decision.note())));
    }
}
