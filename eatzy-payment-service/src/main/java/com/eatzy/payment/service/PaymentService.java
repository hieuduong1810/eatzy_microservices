package com.eatzy.payment.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.payment.designpattern.adapter.AuthServiceClient;
import com.eatzy.payment.designpattern.adapter.OrderServiceClient;
import com.eatzy.payment.designpattern.strategy.PaymentStrategy;
import com.eatzy.payment.designpattern.strategy.PaymentStrategyFactory;
import com.eatzy.payment.domain.enums.TransactionType;
import com.eatzy.payment.domain.Voucher;
import com.eatzy.payment.domain.Wallet;
import com.eatzy.payment.domain.WalletTransaction;
import com.eatzy.payment.designpattern.adapter.SystemConfigServiceClient;
import com.eatzy.payment.dto.request.ReqPaymentInitiateDTO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;

@Service
public class PaymentService {
    private final WalletService walletService;
    private final WalletTransactionService walletTransactionService;
    private final VoucherService voucherService;
    private final AuthServiceClient authServiceClient;
    private final OrderServiceClient orderServiceClient;
    private final PaymentStrategyFactory paymentStrategyFactory;
    private final SystemConfigServiceClient systemConfigServiceClient;

    public PaymentService(WalletService walletService,
            WalletTransactionService walletTransactionService,
            VoucherService voucherService,
            AuthServiceClient authServiceClient,
            OrderServiceClient orderServiceClient,
            PaymentStrategyFactory paymentStrategyFactory,
            SystemConfigServiceClient systemConfigServiceClient) {
        this.walletService = walletService;
        this.walletTransactionService = walletTransactionService;
        this.voucherService = voucherService;
        this.authServiceClient = authServiceClient;
        this.orderServiceClient = orderServiceClient;
        this.paymentStrategyFactory = paymentStrategyFactory;
        this.systemConfigServiceClient = systemConfigServiceClient;
    }

    private Long getAdminId() {
        try {
            Map<String, Object> response = authServiceClient.getUserByEmail("admin@gmail.com");
            if (response != null && response.containsKey("id")) {
                return ((Number) response.get("id")).longValue();
            }
        } catch (Exception e) {
            System.err.println("Error fetching getAdminId from auth service: " + e.getMessage());
        }
        return null;
    }

    public Map<String, Object> initiatePayment(ReqPaymentInitiateDTO req)
            throws Exception {
        PaymentStrategy strategy = paymentStrategyFactory
                .getStrategy(req.getMethod());
        return strategy.initiatePayment(req);
    }

    public Map<String, Object> handleCallback(String method, Map<String, String> queryParams) throws Exception {
        PaymentStrategy strategy = paymentStrategyFactory.getStrategy(method);
        return strategy.processCallback(queryParams);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> processRefund(Long orderId, Long customerId, BigDecimal refundAmount)
            throws IdInvalidException {
        Map<String, Object> result = new HashMap<>();

        validatePaymentAmount(orderId, refundAmount);

        Long adminId = getAdminId();
        if (adminId == null)
            throw new IdInvalidException("Admin user not found");

        Wallet adminWallet = walletService.getWalletByUserId(adminId);
        if (adminWallet == null)
            throw new IdInvalidException("Admin wallet not found");

        if (adminWallet.getBalance().compareTo(refundAmount) < 0) {
            result.put("success", false);
            result.put("message", "Insufficient admin wallet balance for refund");
            return result;
        }

        Wallet customerWallet = walletService.getWalletByUserId(customerId);
        if (customerWallet == null)
            throw new IdInvalidException("Customer wallet not found");

        WalletTransaction adminTransaction = WalletTransaction.builder()
                .wallet(adminWallet)
                .transactionType(TransactionType.REFUND)
                .amount(refundAmount.negate())
                .balanceAfter(adminWallet.getBalance().subtract(refundAmount))
                .description("Refund for order #" + orderId)
                .orderId(orderId)
                .status("SUCCESS")
                .transactionDate(Instant.now())
                .build();
        walletTransactionService.createWalletTransaction(adminTransaction);

        WalletTransaction customerTransaction = WalletTransaction.builder()
                .wallet(customerWallet)
                .transactionType(TransactionType.REFUND)
                .amount(refundAmount)
                .balanceAfter(customerWallet.getBalance().add(refundAmount))
                .description("Refund for order #" + orderId)
                .orderId(orderId)
                .status("SUCCESS")
                .transactionDate(Instant.now())
                .build();
        walletTransactionService.createWalletTransaction(customerTransaction);

        result.put("success", true);
        result.put("message", "Refund successful");
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> processCODPaymentOnDelivery(Long orderId, Long driverId, BigDecimal totalAmount)
            throws IdInvalidException {
        Map<String, Object> result = new HashMap<>();

        validatePaymentAmount(orderId, totalAmount);

        Wallet driverWallet = walletService.getWalletByUserId(driverId);
        if (driverWallet == null)
            throw new IdInvalidException("Driver wallet not found");

        Long adminId = getAdminId();
        if (adminId == null)
            throw new IdInvalidException("Admin user not found");
        Wallet adminWallet = walletService.getWalletByUserId(adminId);
        if (adminWallet == null)
            throw new IdInvalidException("Admin wallet not found");

        WalletTransaction driverTransaction = WalletTransaction.builder()
                .wallet(driverWallet)
                .transactionType(TransactionType.PAYMENT)
                .amount(totalAmount.negate())
                .balanceAfter(driverWallet.getBalance().subtract(totalAmount))
                .description("Payment for order #" + orderId)
                .orderId(orderId)
                .status("SUCCESS")
                .transactionDate(Instant.now())
                .build();
        walletTransactionService.createWalletTransaction(driverTransaction);

        WalletTransaction adminTransaction = WalletTransaction.builder()
                .wallet(adminWallet)
                .transactionType(TransactionType.COD_RECEIVED)
                .amount(totalAmount)
                .balanceAfter(adminWallet.getBalance().add(totalAmount))
                .description("COD payment received from order #" + orderId)
                .orderId(orderId)
                .status("SUCCESS")
                .transactionDate(Instant.now())
                .build();
        walletTransactionService.createWalletTransaction(adminTransaction);

        result.put("success", true);
        result.put("message", "COD payment recorded successfully");
        return result;
    }

    private void validatePaymentAmount(Long orderId, BigDecimal amount) throws IdInvalidException {
        if (orderId == null || amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IdInvalidException("Order ID and positive payment amount are required");
        }
    }

    public Map<String, BigDecimal> calculateCommissions(BigDecimal deliveryFee, BigDecimal subtotal) {
        Map<String, BigDecimal> commissions = new HashMap<>();

        BigDecimal driverCommissionPercent = requiredPercent("DRIVER_COMMISSION_RATE");
        BigDecimal restaurantCommissionPercent = requiredPercent("RESTAURANT_COMMISSION_RATE");

        BigDecimal driverCommission = BigDecimal.ZERO;
        if (deliveryFee != null) {
            driverCommission = deliveryFee.multiply(driverCommissionPercent).divide(new BigDecimal("100"), 2,
                    BigDecimal.ROUND_HALF_UP);
        }

        BigDecimal restaurantCommission = BigDecimal.ZERO;
        if (subtotal != null) {
            restaurantCommission = subtotal.multiply(restaurantCommissionPercent).divide(new BigDecimal("100"), 2,
                    BigDecimal.ROUND_HALF_UP);
        }

        commissions.put("driverCommission", driverCommission);
        commissions.put("restaurantCommission", restaurantCommission);
        commissions.put("driverEarnings",
                deliveryFee != null ? deliveryFee.subtract(driverCommission) : BigDecimal.ZERO);
        commissions.put("restaurantEarnings",
                subtotal != null ? subtotal.subtract(restaurantCommission) : BigDecimal.ZERO);
        return commissions;
    }

    @Transactional(readOnly = true)
    public BigDecimal calculateVoucherDiscount(List<Long> voucherIds, BigDecimal subtotal, Long restaurantId,
            Long customerId, BigDecimal deliveryFee) {
        if (voucherIds == null || voucherIds.isEmpty()) return BigDecimal.ZERO;
        if (voucherIds.size() > 20 || voucherIds.stream().anyMatch(id -> id == null || id <= 0)
                || restaurantId == null || restaurantId <= 0 || customerId != null && customerId <= 0)
            throw new IllegalArgumentException("Valid quote identities and at most 20 vouchers are required");
        BigDecimal shipping = deliveryFee == null ? BigDecimal.ZERO : deliveryFee;
        VoucherDiscountPolicy.validateOrderAmounts(subtotal, shipping);
        var eligible = new java.util.ArrayList<Voucher>();
        Instant now = Instant.now();
        for (Long id : voucherIds.stream().distinct().sorted().toList()) {
            Voucher v = voucherService.findVoucherEntityById(id);
            if (!VoucherDiscountPolicy.eligible(v, restaurantId, subtotal, customerId, 0, now)) continue;
            long used = v.getUsageLimitPerUser() == null ? 0 : voucherService.countUsage(customerId, id);
            if (VoucherDiscountPolicy.eligible(v, restaurantId, subtotal, customerId, used, now)) eligible.add(v);
        }
        return VoucherDiscountPolicy.discount(eligible, subtotal, shipping);
    }

    /** Commission is owned by system_configuration (15 = 15%). Never substitute a hard-coded rate. */
    private BigDecimal requiredPercent(String key) {
        try {
            Map<String, Object> config = systemConfigServiceClient.getSystemConfigurationByKey(key);
            BigDecimal value = new BigDecimal(config.get("configValue").toString().trim());
            if (value.signum() < 0 || value.compareTo(new BigDecimal("100")) > 0)
                throw new IllegalArgumentException("Percentage out of range");
            return value;
        } catch (RuntimeException unavailable) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "Commission configuration is unavailable: " + key, unavailable);
        }
    }
}
