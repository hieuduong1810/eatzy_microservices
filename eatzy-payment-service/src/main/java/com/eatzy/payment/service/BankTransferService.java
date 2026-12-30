package com.eatzy.payment.service;

import com.eatzy.payment.domain.BankTransfer;
import com.eatzy.payment.domain.BankTransfer.Status;
import com.eatzy.payment.domain.OrderPayment;
import com.eatzy.payment.domain.WalletTopUp;
import com.eatzy.payment.dto.response.ResBankTransferPaymentDTO;
import com.eatzy.payment.repository.BankTransferRepository;
import com.eatzy.payment.repository.OrderPaymentRepository;
import com.eatzy.payment.repository.WalletTopUpRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Books every bank transfer once: on the order or the top-up it pays, back to the customer, or for an admin to look at. */
@Slf4j
@Service
public class BankTransferService {
    private static final String METHOD = "SEPAY";

    private final BankTransferRepository transfers;
    private final OrderPaymentRepository payments;
    private final WalletTopUpRepository topUps;
    private final PaymentParticipantService participant;
    private final SepayIntentService sepay;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;

    public BankTransferService(BankTransferRepository transfers, OrderPaymentRepository payments,
            WalletTopUpRepository topUps, PaymentParticipantService participant, SepayIntentService sepay, ObjectMapper json,
            PlatformTransactionManager manager) {
        this.transfers = transfers;
        this.payments = payments;
        this.topUps = topUps;
        this.participant = participant;
        this.sepay = sepay;
        this.json = json;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** Returns only after the transfer is stored: SePay sends it again as long as it does not hear of success. */
    public void receiveWebhook(byte[] body, String signature, String timestamp) {
        sepay.verify(body, signature, timestamp);
        try {
            JsonNode message = json.readTree(body);
            if (message == null || !message.isObject()) throw new IllegalArgumentException("Transfer expected");
            SepayTransfer transfer = SepayTransfer.fromWebhook(message);
            if (transfer != null) receive(transfer);
        } catch (IOException | IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid transfer");
        }
    }

    /** Says whether the transfer was new. */
    public boolean receive(SepayTransfer transfer) {
        String fingerprint = transfer.fingerprint();
        if (transfers.existsByFingerprint(fingerprint)) return false;
        try {
            return Boolean.TRUE.equals(transaction.execute(tx -> {
                BankTransfer row = store(transfer, fingerprint);
                book(transfer, row);
                log.info("Bank transfer booked: id={}, order={}, top-up={}, status={}", row.getId(), row.getOrderId(),
                        row.getTopUpId(), row.getStatus());
                return true;
            }));
        } catch (DataIntegrityViolationException race) {
            // The webhook and the reconciliation, or two webhooks, at the same moment: one of them booked it
            if (transfers.existsByFingerprint(fingerprint)) return false;
            throw race;
        }
    }

    private BankTransfer store(SepayTransfer transfer, String fingerprint) {
        BankTransfer row = new BankTransfer();
        row.setFingerprint(fingerprint);
        row.setProviderId(cut(transfer.providerId(), 64));
        row.setReferenceCode(cut(transfer.referenceCode(), 100));
        row.setAccountNumber(cut(transfer.accountNumber(), 64));
        row.setAmount(transfer.amount());
        row.setContent(transfer.content());
        row.setTransferredAt(transfer.transferredAt());
        row.setReceivedAt(Instant.now());
        row.setRawJson(transfer.rawJson());
        row.setStatus(Status.UNMATCHED);
        // Claims the transfer before any money is booked for it
        return transfers.saveAndFlush(row);
    }

    private void book(SepayTransfer transfer, BankTransfer row) {
        if (!sepay.isOurAccount(transfer)) {
            row.setNote("Went to another account");
            return;
        }
        String code = sepay.findCode(transfer);
        row.setPaymentCode(code);
        OrderPayment payment = code == null ? null : payments.findLockedByProviderReference(code).orElse(null);
        if (payment != null && METHOD.equals(payment.getMethod())) {
            pay(payment, transfer, row);
            return;
        }
        WalletTopUp topUp = code == null ? null : topUps.findLockedByCode(code).orElse(null);
        if (topUp != null) fill(topUp, transfer, row);
        else row.setNote("Nothing waits for this code");
    }

    private void pay(OrderPayment payment, SepayTransfer transfer, BankTransfer row) {
        row.setOrderId(payment.getOrderId());
        if (payment.getProviderTransaction() != null) {
            row.setStatus(Status.NEEDS_REVIEW);
            row.setNote("The order was paid before");
        } else if (payment.getAmount().compareTo(transfer.amount()) != 0) {
            row.setStatus(Status.NEEDS_REVIEW);
            row.setNote("The order costs " + payment.getAmount().toBigInteger() + " VND");
        } else {
            participant.capture(payment, "SEPAY-" + row.getId());
            row.setStatus(payment.isCancelled() ? Status.REFUNDED : Status.MATCHED);
        }
    }

    /** Also after its time: nothing was cancelled meanwhile, and the money belongs into this wallet. */
    private void fill(WalletTopUp topUp, SepayTransfer transfer, BankTransfer row) {
        row.setTopUpId(topUp.getId());
        if (topUp.getStatus() == WalletTopUp.Status.PAID) {
            row.setStatus(Status.NEEDS_REVIEW);
            row.setNote("The top-up was paid before");
        } else if (topUp.getAmount().compareTo(transfer.amount()) != 0) {
            row.setStatus(Status.NEEDS_REVIEW);
            row.setNote("The top-up is of " + topUp.getAmount().toBigInteger() + " VND");
        } else {
            credit(topUp, transfer.amount());
            row.setStatus(Status.MATCHED);
        }
    }

    private void credit(WalletTopUp topUp, BigDecimal amount) {
        participant.deposit(topUp.getUserId(), amount, "Bank transfer top-up");
        if (topUp.getStatus() == WalletTopUp.Status.PAID) return;
        topUp.setAmount(amount);
        topUp.setStatus(WalletTopUp.Status.PAID);
        topUp.setPaidAt(Instant.now());
    }

    /** What the page of the QR shows, only to the customer of the order. */
    public ResBankTransferPaymentDTO describe(Long orderId, Long customerId) {
        OrderPayment payment = payments.findById(orderId)
                .filter(found -> METHOD.equals(found.getMethod()) && found.getCustomerId().equals(customerId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
        boolean isWaiting = "WAITING_PAYMENT".equals(payment.getStatus());
        return new ResBankTransferPaymentDTO(orderId, payment.getStatus(), payment.getAmount(), payment.getExpiresAt(),
                transfers.existsByOrderIdAndStatus(orderId, Status.NEEDS_REVIEW), isWaiting
                        ? sepay.describe(payment.getProviderReference(), payment.getAmount()) : null);
    }

    public Page<BankTransfer> list(Status status, Pageable pageable) {
        return status == null ? transfers.findAll(pageable) : transfers.findByStatus(status, pageable);
    }

    /** `toWallet` puts the amount into the wallet of the customer; otherwise it was settled outside Eatzy. */
    public BankTransfer resolve(Long id, boolean toWallet, String note) {
        return transaction.execute(tx -> {
            BankTransfer row = transfers.findLockedById(id)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transfer not found"));
            if (!List.of(Status.NEEDS_REVIEW, Status.UNMATCHED).contains(row.getStatus()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Transfer is already settled");
            if (toWallet) {
                if (row.getTopUpId() != null) credit(topUps.findLockedById(row.getTopUpId()).orElseThrow(), row.getAmount());
                else if (row.getOrderId() != null) participant.creditCustomer(row.getOrderId(), row.getAmount());
                else throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Transfer belongs to no customer");
            }
            row.setStatus(Status.RESOLVED);
            row.setResolvedAt(Instant.now());
            if (note != null && !note.isBlank()) row.setNote(cut(note.trim(), 255));
            return row;
        });
    }

    private static String cut(String value, int length) {
        return value == null || value.length() <= length ? value : value.substring(0, length);
    }
}
