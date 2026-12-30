package com.eatzy.payment.service;

import com.eatzy.payment.config.VNPayConfiguration;
import com.eatzy.payment.domain.OrderPayment;
import com.eatzy.payment.util.VNPayUtil;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Signing and reconciliation operate against persisted, server-priced intents. */
@Service
public class VNPayIntentService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private final VNPayConfiguration config;

    public VNPayIntentService(VNPayConfiguration config) { this.config = config; }

    public void initialize(OrderPayment payment, String ipAddress) {
        requireConfiguration();
        payment.setProviderReference(payment.getOrderId() + "_" + UUID.randomUUID().toString().replace("-", ""));
        payment.setExpiresAt(Instant.now().plusSeconds(15 * 60));
        Map<String, String> fields = new TreeMap<>();
        fields.put("vnp_Version", "2.1.0");
        fields.put("vnp_Command", "pay");
        fields.put("vnp_TmnCode", config.getTmnCode());
        fields.put("vnp_Amount", amount(payment.getAmount()));
        fields.put("vnp_CurrCode", "VND");
        fields.put("vnp_TxnRef", payment.getProviderReference());
        fields.put("vnp_OrderInfo", "Thanh toan don hang " + payment.getOrderId());
        fields.put("vnp_OrderType", "other");
        fields.put("vnp_Locale", "vn");
        fields.put("vnp_ReturnUrl", config.getReturnUrl());
        fields.put("vnp_IpAddr", ipAddress == null || ipAddress.isBlank() ? "127.0.0.1" : ipAddress);
        fields.put("vnp_CreateDate", FORMAT.format(payment.getCreatedAt().atZone(ZONE)));
        fields.put("vnp_ExpireDate", FORMAT.format(payment.getExpiresAt().atZone(ZONE)));
        String query = canonical(fields);
        payment.setPaymentUrl(config.getUrl() + "?" + query + "&vnp_SecureHash="
                + VNPayUtil.hmacSHA512(config.getHashSecret(), query));
    }

    public Map<String, String> verify(Map<String, String> input) {
        requireConfiguration();
        Map<String, String> fields = new TreeMap<>(input);
        String received = fields.remove("vnp_SecureHash");
        fields.remove("vnp_SecureHashType");
        if (received == null || !received.matches("[a-fA-F0-9]{128}")) bad(VNPayRejection.WRONG_SIGNATURE, "Invalid provider signature");
        String expected = VNPayUtil.hmacSHA512(config.getHashSecret(), canonical(fields));
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII), received.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII))) {
            bad(VNPayRejection.WRONG_SIGNATURE, "Invalid provider signature");
        }
        if (!config.getTmnCode().equals(fields.get("vnp_TmnCode"))) bad(VNPayRejection.OTHER, "Provider merchant does not match");
        if (fields.containsKey("vnp_CurrCode") && !"VND".equals(fields.get("vnp_CurrCode"))) bad(VNPayRejection.OTHER, "Provider currency does not match");
        if (fields.get("vnp_TxnRef") == null || fields.get("vnp_Amount") == null) bad(VNPayRejection.OTHER, "Missing provider reference or amount");
        return fields;
    }

    public void reconcile(OrderPayment payment, Map<String, String> fields) {
        if (!"VNPAY".equals(payment.getMethod()) || !amount(payment.getAmount()).equals(fields.get("vnp_Amount"))) {
            bad(VNPayRejection.WRONG_AMOUNT, "Provider amount or method does not match the payment intent");
        }
        if ("00".equals(fields.get("vnp_ResponseCode")) && "00".equals(fields.get("vnp_TransactionStatus"))) {
            String transaction = fields.get("vnp_TransactionNo");
            if (transaction == null || transaction.isBlank() || "0".equals(transaction)) bad(VNPayRejection.OTHER, "Missing provider transaction number");
            if (payment.getProviderTransaction() != null && !payment.getProviderTransaction().equals(transaction)) {
                bad(VNPayRejection.OTHER, "Provider transaction conflicts with the settled intent");
            }
            try {
                Instant paidAt = LocalDateTime.parse(fields.get("vnp_PayDate"), FORMAT).atZone(ZONE).toInstant();
                if (paidAt.isBefore(payment.getCreatedAt().minusSeconds(300))
                        || paidAt.isAfter(payment.getExpiresAt().plusSeconds(60))) bad(VNPayRejection.OTHER, "Provider payment time is outside the intent window");
            } catch (DateTimeException | NullPointerException ex) {
                bad(VNPayRejection.OTHER, "Invalid provider payment time");
            }
        }
    }

    private String amount(BigDecimal amount) {
        try { return Long.toString(amount.movePointRight(2).longValueExact()); }
        catch (ArithmeticException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid VNPAY amount"); }
    }

    public static String canonical(Map<String, String> fields) {
        return new TreeMap<>(fields).entrySet().stream()
                .filter(entry -> entry.getValue() != null && !entry.getValue().isEmpty())
                .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(Collectors.joining("&"));
    }

    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.US_ASCII); }

    private void requireConfiguration() {
        if (!config.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "VNPAY is not configured");
        }
    }

    private void bad(String code, String message) { throw new VNPayRejection(code, message); }
}
