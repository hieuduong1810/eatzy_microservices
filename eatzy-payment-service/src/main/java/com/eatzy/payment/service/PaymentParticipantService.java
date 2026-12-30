package com.eatzy.payment.service;

import com.eatzy.payment.domain.*;
import com.eatzy.payment.domain.enums.TransactionType;
import com.eatzy.payment.dto.request.PaymentOperationRequest;
import com.eatzy.payment.repository.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Durable Saga participant. A unique operation, the order payment state, wallet balances,
 * ledger and voucher reservations commit together. No RPC or broker call occurs under its locks.
 */
@Service
public class PaymentParticipantService {
    private final PaymentOperationRepository operations;
    private final OrderPaymentRepository payments;
    private final WalletRepository wallets;
    private final WalletTransactionRepository ledger;
    private final VoucherRepository vouchers;
    private final VoucherReservationRepository reservations;
    private final VNPayIntentService vnpay;
    private final SepayIntentService sepay;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;
    private final String treasuryUserId;
    private final EntityManager entityManager;

    public PaymentParticipantService(PaymentOperationRepository operations, OrderPaymentRepository payments,
            WalletRepository wallets, WalletTransactionRepository ledger, VoucherRepository vouchers,
            VoucherReservationRepository reservations, VNPayIntentService vnpay, SepayIntentService sepay, ObjectMapper json,
            PlatformTransactionManager manager, EntityManager entityManager,
            @Value("${eatzy.payment.treasury-user-id:}") String treasuryUserId) {
        this.operations = operations;
        this.payments = payments;
        this.wallets = wallets;
        this.ledger = ledger;
        this.vouchers = vouchers;
        this.reservations = reservations;
        this.vnpay = vnpay;
        this.sepay = sepay;
        this.json = json;
        this.transaction = new TransactionTemplate(manager);
        // Commands own their receipt/ledger transaction; a caller's older snapshot must not defeat usage limits.
        this.transaction.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transaction.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.transaction.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.treasuryUserId = treasuryUserId;
        this.entityManager = entityManager;
    }

    public Map<String, Object> execute(String key, PaymentOperationRequest request) {
        if (request == null || key == null || key.length() > 160 || request.getOrderId() == null || request.getOrderId() <= 0
                || !key.startsWith("order:" + request.getOrderId() + ":")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid order operation key required");
        }
        String hash = fingerprint(request);
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return transaction.execute(tx -> executeOnce(key, hash, request));
            } catch (Rejected rejection) {
                // Business rejection rolls back ALL prior effects, including reserved vouchers.
                try {
                    return transaction.execute(tx -> saveRejected(key, hash, request, rejection.getMessage()));
                } catch (DataIntegrityViolationException race) {
                    var winner = operations.findById(key);
                    if (winner.isPresent()) return replay(winner.get(), hash);
                    if (attempt == 2) throw race;
                }
            } catch (DataIntegrityViolationException race) {
                // Concurrent INSERTs for a new order/wallet or the same operation serialize at the DB.
                // Read only after the failed transaction has rolled back.
                var winner = operations.findById(key);
                if (winner.isPresent()) return replay(winner.get(), hash);
                if (attempt == 2) throw race;
            }
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Retry payment operation");
    }

    private Map<String, Object> executeOnce(String key, String hash, PaymentOperationRequest req) {
        var previous = operations.findById(key);
        if (previous.isPresent()) return replay(previous.get(), hash);
        PaymentOperation operation = newOperation(key, hash, req.getOrderId());
        operation = operations.saveAndFlush(operation); // claim key before any financial side effect
        OrderPayment payment = payments.findLockedByOrderId(req.getOrderId()).orElse(null);
        String action = Objects.toString(req.getAction(), "").toUpperCase(Locale.ROOT);
        if (payment == null) {
            if (!Set.of("INITIATE", "CANCEL").contains(action)) {
                throw new Rejected("Original payment intent does not exist");
            }
            payment = new OrderPayment();
            payment.setOrderId(req.getOrderId());
            payment.setStatus("NEW");
            payment.setCreatedAt(Instant.now());
            payment = payments.saveAndFlush(payment);
        }
        Map<String, Object> result = switch (action) {
            case "INITIATE" -> initiate(payment, req);
            case "CANCEL", "REFUND" -> cancel(payment);
            case "COD_COLLECT" -> collectCod(payment, req);
            case "COD_REVERSE" -> reverseCod(payment, req);
            case "SETTLE" -> settle(payment, req);
            default -> throw new Rejected("Unsupported payment operation");
        };
        operation.setResultJson(writeJson(result));
        return result;
    }

    private Map<String, Object> initiate(OrderPayment payment, PaymentOperationRequest req) {
        if (payment.isCancelled()) throw new Rejected("Order payment was cancelled; capture is prohibited");
        if (!"NEW".equals(payment.getStatus())) {
            if (!Objects.equals(payment.getCustomerId(), req.getCustomerId())
                    || !Objects.equals(payment.getMethod(), Objects.toString(req.getMethod(), "").toUpperCase(Locale.ROOT))
                    || req.getAmount() == null || payment.getAmount().compareTo(req.getAmount()) != 0) {
                throw new Rejected("Order already has a different payment intent");
            }
            return result(payment);
        }
        requireUser(req.getCustomerId());
        BigDecimal amount = money(req.getAmount(), false);
        String method = Objects.toString(req.getMethod(), "").toUpperCase(Locale.ROOT);
        if (!Set.of("COD", "WALLET", "VNPAY", "SEPAY").contains(method)) throw new Rejected("Unsupported payment method");
        payment.setCustomerId(req.getCustomerId());
        payment.setAmount(amount);
        payment.setMethod(method);
        reserveVouchers(req);
        switch (method) {
            case "WALLET" -> {
                transfer(payment, req.getCustomerId(), treasuryId(), amount,
                        TransactionType.PAYMENT, TransactionType.PAYMENT_RECEIVED, false);
                payment.setStatus("PAID");
            }
            case "VNPAY" -> {
                vnpay.initialize(payment, req.getIpAddress());
                payment.setStatus("WAITING_PAYMENT");
            }
            case "SEPAY" -> {
                sepay.initialize(payment);
                payment.setStatus("WAITING_PAYMENT");
            }
            default -> payment.setStatus("UNPAID");
        }
        return result(payment);
    }

    private Map<String, Object> cancel(OrderPayment payment) {
        if (payment.isSettled()) throw new Rejected("A settled order requires a separate audited refund workflow");
        if (payment.isCancelled()) return result(payment);
        if ("PAID".equals(payment.getStatus())) {
            transfer(payment, treasuryId(), payment.getCustomerId(), payment.getAmount(),
                    TransactionType.REFUND, TransactionType.REFUND, true);
            payment.setStatus("REFUNDED");
        } else if ("COD_COLLECTED".equals(payment.getStatus())) {
            transfer(payment, treasuryId(), payment.getDriverId(), payment.getAmount(),
                    TransactionType.REFUND, TransactionType.REFUND, true);
            payment.setDriverId(null);
            payment.setStatus("REFUNDED");
        } else {
            payment.setStatus("CANCELLED");
        }
        payment.setCancelled(true);
        releaseVouchers(payment.getOrderId());
        return result(payment);
    }

    private Map<String, Object> collectCod(OrderPayment payment, PaymentOperationRequest req) {
        if (payment.isCancelled() || payment.isSettled() || !"COD".equals(payment.getMethod())) {
            throw new Rejected("Order is not eligible for COD collection");
        }
        requireUser(req.getDriverId());
        if ("COD_COLLECTED".equals(payment.getStatus())) {
            if (!Objects.equals(payment.getDriverId(), req.getDriverId())) throw new Rejected("COD is held by another driver");
            return result(payment);
        }
        if (!"UNPAID".equals(payment.getStatus())) throw new Rejected("Invalid COD state");
        // Always collect the stored server-priced amount, never a later caller-supplied amount.
        transfer(payment, req.getDriverId(), treasuryId(), payment.getAmount(),
                TransactionType.PAYMENT, TransactionType.COD_RECEIVED, false);
        payment.setDriverId(req.getDriverId());
        payment.setStatus("COD_COLLECTED");
        return result(payment);
    }

    private Map<String, Object> reverseCod(OrderPayment payment, PaymentOperationRequest req) {
        if (payment.isSettled()) throw new Rejected("Settled COD cannot be released");
        if ("COD_COLLECTED".equals(payment.getStatus())) {
            if (!Objects.equals(payment.getDriverId(), req.getDriverId())) throw new Rejected("COD driver does not match");
            transfer(payment, treasuryId(), payment.getDriverId(), payment.getAmount(),
                    TransactionType.REFUND, TransactionType.REFUND, true);
            payment.setDriverId(null);
            payment.setStatus(payment.isCancelled() ? "REFUNDED" : "UNPAID");
        }
        return result(payment);
    }

    private Map<String, Object> settle(OrderPayment payment, PaymentOperationRequest req) {
        if (payment.isSettled()) return result(payment);
        if (payment.isCancelled() || !Set.of("PAID", "COD_COLLECTED").contains(payment.getStatus())) {
            throw new Rejected("Only collected, uncancelled payments can be settled");
        }
        requireUser(req.getDriverId());
        requireUser(req.getRestaurantOwnerId());
        if ("COD".equals(payment.getMethod()) && !Objects.equals(payment.getDriverId(), req.getDriverId())) {
            throw new Rejected("Delivery driver does not match the COD holder");
        }
        BigDecimal driver = money(req.getDriverEarning(), true);
        BigDecimal restaurant = money(req.getRestaurantEarning(), true);
        Long treasury = treasuryId();
        if (treasury.equals(req.getDriverId()) || treasury.equals(req.getRestaurantOwnerId())) {
            throw new Rejected("Treasury cannot be its own settlement beneficiary");
        }
        // Lock all participants in a deterministic order, and debit/credit as one local transaction.
        Map<Long, Wallet> locked = lockWallets(List.of(treasury, req.getDriverId(), req.getRestaurantOwnerId()));
        BigDecimal total = driver.add(restaurant);
        if (locked.get(treasury).getBalance().compareTo(total) < 0) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Treasury settlement requires funding");
        }
        post(payment, locked.get(treasury), total.negate(), TransactionType.COMMISSION_PAID);
        post(payment, locked.get(req.getDriverId()), driver, TransactionType.DELIVERY_EARNING);
        post(payment, locked.get(req.getRestaurantOwnerId()), restaurant, TransactionType.RESTAURANT_EARNING);
        payment.setSettled(true);
        payment.setStatus("SETTLED");
        return result(payment);
    }

    private void transfer(OrderPayment payment, Long from, Long to, BigDecimal amount,
            TransactionType debitType, TransactionType creditType, boolean retryableInsufficientFunds) {
        requireUser(from);
        requireUser(to);
        if (from.equals(to)) throw new Rejected("Sender and recipient must differ");
        Map<Long, Wallet> locked = lockWallets(List.of(from, to));
        if (locked.get(from).getBalance().compareTo(amount) < 0) {
            if (retryableInsufficientFunds) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Treasury refund requires funding");
            }
            throw new Rejected("Insufficient wallet balance");
        }
        post(payment, locked.get(from), amount.negate(), debitType);
        post(payment, locked.get(to), amount, creditType);
    }

    private Map<Long, Wallet> lockWallets(List<Long> users) {
        List<Long> sorted = users.stream().distinct().sorted().toList();
        for (Long user : sorted) {
            if (wallets.findByUserId(user).isEmpty()) {
                wallets.saveAndFlush(Wallet.builder().userId(user).balance(BigDecimal.ZERO).build());
            }
        }
        Map<Long, Wallet> result = new HashMap<>();
        wallets.lockByUserIds(sorted).forEach(wallet -> {
            // The existence checks may have loaded an older snapshot before the lock was acquired.
            entityManager.refresh(wallet);
            result.put(wallet.getUserId(), wallet);
        });
        return result;
    }

    private void post(OrderPayment payment, Wallet wallet, BigDecimal amount, TransactionType type) {
        post(payment.getOrderId(), wallet, amount, type, type + " for order #" + payment.getOrderId());
    }

    private void post(Long orderId, Wallet wallet, BigDecimal amount, TransactionType type, String description) {
        if (amount.signum() == 0) return;
        wallet.setBalance(wallet.getBalance().add(amount));
        ledger.save(WalletTransaction.builder().wallet(wallet).amount(amount).balanceAfter(wallet.getBalance())
                .transactionType(type).status("SUCCESS").orderId(orderId)
                .description(description)
                .createdAt(Instant.now()).transactionDate(Instant.now()).build());
    }

    private void reserveVouchers(PaymentOperationRequest req) {
        BigDecimal subtotal = money(req.getSubtotal(), true);
        BigDecimal delivery = money(req.getDeliveryFee(), true);
        var ids = req.getVoucherIds() == null ? List.<Long>of() : req.getVoucherIds();
        if (ids.size() > 20 || ids.stream().anyMatch(id -> id == null || id <= 0))
            throw new Rejected("At most 20 valid voucher IDs are allowed");
        Instant now = Instant.now();
        var selected = new ArrayList<Voucher>();
        for (Long id : ids.stream().distinct().sorted().toList()) {
            Voucher voucher = vouchers.findLockedById(id).orElseThrow(() -> new Rejected("Voucher does not exist"));
            long usage = voucher.getUsageLimitPerUser() == null ? 0
                    : reservations.countByVoucherIdAndCustomerIdAndActiveTrue(id, req.getCustomerId());
            if (!VoucherDiscountPolicy.eligible(voucher, req.getRestaurantId(), subtotal, req.getCustomerId(), usage, now))
                throw new Rejected("Voucher is no longer eligible; request a new quote");
            selected.add(voucher);
        }
        BigDecimal discount = VoucherDiscountPolicy.discount(selected, subtotal, delivery);
        BigDecimal quoted = req.getDiscountAmount() == null ? BigDecimal.ZERO : money(req.getDiscountAmount(), true);
        if (discount.compareTo(quoted) != 0 || money(req.getAmount(), true).compareTo(subtotal.add(delivery).subtract(discount)) != 0)
            throw new Rejected("Voucher quote or payable amount changed; request a new quote");
        for (Voucher voucher : selected) {
            if (voucher.getRemainingQuantity() != null) voucher.setRemainingQuantity(voucher.getRemainingQuantity() - 1);
            VoucherReservation reservation = new VoucherReservation();
            reservation.setOrderId(req.getOrderId()); reservation.setCustomerId(req.getCustomerId());
            reservation.setVoucherId(voucher.getId()); reservation.setActive(true); reservations.save(reservation);
        }
    }

    private void releaseVouchers(Long orderId) {
        for (VoucherReservation reservation : reservations.findByOrderIdAndActiveTrueOrderByVoucherId(orderId)) {
            vouchers.findLockedById(reservation.getVoucherId()).ifPresent(voucher -> {
                if (voucher.getRemainingQuantity() != null) voucher.setRemainingQuantity(voucher.getRemainingQuantity() + 1);
            });
            reservation.setActive(false);
        }
    }

    /** A verified provider callback commits locally; order Saga polls this durable result. */
    public Map<String, Object> providerCallback(Map<String, String> parameters) {
        Map<String, String> verified = vnpay.verify(parameters);
        return transaction.execute(tx -> {
            OrderPayment payment = payments.findLockedByProviderReference(verified.get("vnp_TxnRef"))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown provider reference"));
            vnpay.reconcile(payment, verified);
            if (payment.getProviderTransaction() != null) return result(payment);
            if (!"00".equals(verified.get("vnp_ResponseCode")) || !"00".equals(verified.get("vnp_TransactionStatus"))) {
                // Failed browser returns are not proof that capture cannot complete; keep reconciliation open.
                return Map.of("success", false, "terminal", false, "status", payment.getStatus(), "message", "Provider has not confirmed payment");
            }
            capture(payment, verified.get("vnp_TransactionNo"));
            return result(payment);
        });
    }

    /**
     * Provider money enters the system exactly once, on a verified durable payment intent. The caller holds
     * the lock of the payment in its own transaction. After a cancellation it goes on to the customer.
     */
    void capture(OrderPayment payment, String providerTransaction) {
        if (payment.getProviderTransaction() != null) throw new IllegalStateException("Payment was captured before");
        Long treasury = treasuryId();
        Map<Long, Wallet> locked = lockWallets(payment.isCancelled()
                ? List.of(treasury, payment.getCustomerId()) : List.of(treasury));
        post(payment, locked.get(treasury), payment.getAmount(), TransactionType.PAYMENT_RECEIVED);
        payment.setProviderTransaction(providerTransaction);
        payment.setStatus("PAID");
        if (payment.isCancelled()) {
            post(payment, locked.get(treasury), payment.getAmount().negate(), TransactionType.REFUND);
            post(payment, locked.get(payment.getCustomerId()), payment.getAmount(), TransactionType.REFUND);
            payment.setStatus("REFUNDED");
        }
    }

    /** Money that came in for an order but does not pay it. The caller makes sure that it happens once. */
    void creditCustomer(Long orderId, BigDecimal amount) {
        OrderPayment payment = payments.findLockedByOrderId(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
        Long treasury = treasuryId();
        Map<Long, Wallet> locked = lockWallets(List.of(treasury, payment.getCustomerId()));
        post(payment, locked.get(treasury), amount, TransactionType.PAYMENT_RECEIVED);
        post(payment, locked.get(treasury), amount.negate(), TransactionType.REFUND);
        post(payment, locked.get(payment.getCustomerId()), amount, TransactionType.REFUND);
    }

    /** Money from outside for a wallet, not for an order. The caller makes sure that it happens once. */
    void deposit(Long userId, BigDecimal amount, String description) {
        post(null, lockWallets(List.of(userId)).get(userId), amount, TransactionType.DEPOSIT, description);
    }

    public Map<String, Object> status(Long orderId) {
        return payments.findById(orderId).map(this::result)
                .orElseGet(() -> Map.of("success", false, "terminal", false, "status", "NOT_FOUND"));
    }

    private Map<String, Object> result(OrderPayment payment) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("terminal", !"WAITING_PAYMENT".equals(payment.getStatus()));
        result.put("status", payment.getStatus());
        result.put("orderId", payment.getOrderId());
        result.put("amount", payment.getAmount());
        result.put("customerId", payment.getCustomerId());
        result.put("message", "Payment operation recorded");
        result.put("redirect", "WAITING_PAYMENT".equals(payment.getStatus()));
        if (payment.getPaymentUrl() != null) result.put("paymentUrl", payment.getPaymentUrl());
        if (payment.getProviderReference() != null) result.put("providerReference", payment.getProviderReference());
        return result;
    }

    private Map<String, Object> saveRejected(String key, String hash, PaymentOperationRequest req, String reason) {
        var existing = operations.findById(key);
        if (existing.isPresent()) return replay(existing.get(), hash);
        Map<String, Object> result = Map.of("success", false, "terminal", true, "status", "REJECTED", "message", reason);
        PaymentOperation rejected = newOperation(key, hash, req.getOrderId());
        rejected.setResultJson(writeJson(result));
        operations.saveAndFlush(rejected);
        return result;
    }

    private PaymentOperation newOperation(String key, String hash, Long orderId) {
        PaymentOperation operation = new PaymentOperation();
        operation.setOperationKey(key);
        operation.setPayloadHash(hash);
        operation.setOrderId(orderId);
        operation.setResultJson("{}");
        operation.setCreatedAt(Instant.now());
        return operation;
    }

    private Map<String, Object> replay(PaymentOperation operation, String hash) {
        if (!operation.getPayloadHash().equals(hash)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Operation key was reused with a different payload");
        }
        try {
            return json.readValue(operation.getResultJson(), new TypeReference<Map<String, Object>>() { });
        } catch (Exception ex) {
            throw new IllegalStateException("Stored payment result is invalid", ex);
        }
    }

    private String fingerprint(PaymentOperationRequest req) {
        try {
            TreeMap<String, Object> values = json.convertValue(req, new TypeReference<TreeMap<String, Object>>() { });
            // Money scale differences are not different business requests.
            for (String key : List.of("amount", "driverEarning", "restaurantEarning", "subtotal", "deliveryFee", "discountAmount")) {
                if (values.get(key) != null) values.put(key, new BigDecimal(values.get(key).toString()).stripTrailingZeros().toPlainString());
            }
            if (req.getVoucherIds() != null) values.put("voucherIds", req.getVoucherIds().stream().distinct().sorted().toList());
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(values)));
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid operation payload");
        }
    }

    private String writeJson(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception ex) { throw new IllegalStateException("Cannot persist payment result", ex); }
    }

    private Long treasuryId() {
        try {
            long id = Long.parseLong(treasuryUserId);
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Payment treasury is not configured");
        }
    }

    private void requireUser(Long userId) {
        if (userId == null || userId <= 0) throw new Rejected("Valid participant user ID required");
    }

    private BigDecimal money(BigDecimal value, boolean allowZero) {
        if (value == null || value.signum() < 0 || (!allowZero && value.signum() == 0)
                || value.compareTo(new BigDecimal("9999999999999.99")) > 0) throw new Rejected("Invalid monetary amount");
        try { return value.setScale(2, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException ex) { throw new Rejected("Amount may have at most two decimal places"); }
    }

    private static class Rejected extends RuntimeException {
        Rejected(String message) { super(message); }
    }
}
