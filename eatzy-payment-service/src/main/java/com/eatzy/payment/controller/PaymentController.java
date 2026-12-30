package com.eatzy.payment.controller;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.payment.dto.request.ReqPaymentInitiateDTO;
import com.eatzy.payment.repository.WalletRepository;
import com.eatzy.payment.service.PaymentService;
import com.eatzy.payment.service.PaymentParticipantService;
import com.eatzy.payment.service.VNPayRejection;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/payment")
public class PaymentController {

    private final PaymentService paymentService;
    private final WalletRepository walletRepository;
    private final PaymentParticipantService participant;

    public PaymentController(PaymentService paymentService, WalletRepository walletRepository, PaymentParticipantService participant) {
        this.paymentService = paymentService;
        this.walletRepository = walletRepository;
        this.participant = participant;
    }

    @PreAuthorize("denyAll()")
    @PostMapping("/initiate")
    public ResponseEntity<Map<String, Object>> initiatePayment(@RequestBody ReqPaymentInitiateDTO req) throws Exception {
        return ResponseEntity.ok(paymentService.initiatePayment(req));
    }

    /**
     * The result of a payment, signed by VNPay: sent by its server (IPN), and by the web or the app when the customer
     * comes back with it. A text, as VNPay reads RspCode at the top level and objects are wrapped in the envelope of the
     * API. Without an answer it knows, VNPay sends the same result again and again.
     */
    @GetMapping("/vnpay/callback")
    public ResponseEntity<String> vnpayCallback(@RequestParam Map<String, String> params) {
        try {
            participant.providerCallback(params);
            return vnpayAnswer("00", "Confirm Success");
        } catch (VNPayRejection rejection) {
            log.warn("VNPAY result refused: code={}, reason={}", rejection.getCode(), rejection.getReason());
            return vnpayAnswer(rejection.getCode(), rejection.getReason());
        }
    }

    private static ResponseEntity<String> vnpayAnswer(String code, String message) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                .body("{\"RspCode\":\"" + code + "\",\"Message\":\"" + message + "\"}");
    }

    @PreAuthorize("denyAll()")
    @PostMapping("/cod/delivery")
    public ResponseEntity<Map<String, Object>> processCODPaymentOnDelivery(
            @RequestParam("orderId") Long orderId,
            @RequestParam("driverId") Long driverId,
            @RequestParam("amount") BigDecimal amount) throws IdInvalidException {
        return ResponseEntity.ok(paymentService.processCODPaymentOnDelivery(orderId, driverId, amount));
    }

    @PreAuthorize("denyAll()")
    @PostMapping("/refund")
    public ResponseEntity<Map<String, Object>> processRefund(
            @RequestParam("orderId") Long orderId,
            @RequestParam("customerId") Long customerId,
            @RequestParam("amount") BigDecimal amount) throws IdInvalidException {
        return ResponseEntity.ok(paymentService.processRefund(orderId, customerId, amount));
    }

    @GetMapping("/calculate-commissions")
    public ResponseEntity<Map<String, BigDecimal>> calculateCommissions(
            @RequestParam(value = "deliveryFee", required = false) BigDecimal deliveryFee,
            @RequestParam(value = "subtotal", required = false) BigDecimal subtotal) {
        return ResponseEntity.ok(paymentService.calculateCommissions(deliveryFee, subtotal));
    }

    @PostMapping("/calculate-discount")
    public ResponseEntity<BigDecimal> calculateVoucherDiscount(@RequestBody CalculateDiscountReq req) {
        BigDecimal discount = paymentService.calculateVoucherDiscount(
                req.getVoucherIds(),
                req.getSubtotal(),
                req.getRestaurantId(),
                req.getCustomerId(),
                req.getDeliveryFee());
        return ResponseEntity.ok(discount);
    }

    public static class CalculateDiscountReq {
        private List<Long> voucherIds;
        private BigDecimal subtotal;
        private Long restaurantId;
        private Long customerId;
        private BigDecimal deliveryFee;

        public List<Long> getVoucherIds() {
            return voucherIds;
        }

        public void setVoucherIds(List<Long> voucherIds) {
            this.voucherIds = voucherIds;
        }

        public BigDecimal getSubtotal() {
            return subtotal;
        }

        public void setSubtotal(BigDecimal subtotal) {
            this.subtotal = subtotal;
        }

        public Long getRestaurantId() {
            return restaurantId;
        }

        public void setRestaurantId(Long restaurantId) {
            this.restaurantId = restaurantId;
        }

        public Long getCustomerId() {
            return customerId;
        }

        public void setCustomerId(Long customerId) {
            this.customerId = customerId;
        }

        public BigDecimal getDeliveryFee() {
            return deliveryFee;
        }

        public void setDeliveryFee(BigDecimal deliveryFee) {
            this.deliveryFee = deliveryFee;
        }
    }

    /**
     * Check which driver user IDs have wallet balance > 0.
     * Matches eatzy_backend: balance > 0 check in assignDriver business logic.
     */
    @PreAuthorize("hasAuthority('ROLE_INTERNAL_ORDER')")
    @PostMapping("/internal/wallets/validate-balance")
    public ResponseEntity<List<Long>> validateDriverWalletBalances(@RequestBody List<Long> userIds) {
        if (userIds != null && userIds.size() > 100) throw new IllegalArgumentException("At most 100 driver IDs are allowed");
        if (userIds == null || userIds.isEmpty()) {
            return ResponseEntity.ok(List.of());
        }
        List<Long> validUserIds = walletRepository.findUserIdsWithPositiveBalance(userIds);
        return ResponseEntity.ok(validUserIds);
    }
}
