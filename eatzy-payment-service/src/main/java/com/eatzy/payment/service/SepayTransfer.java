package com.eatzy.payment.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;

/** An incoming transfer, the same whether SePay sent it to the webhook or listed it in its API. */
public record SepayTransfer(String providerId, String referenceCode, String accountNumber, String virtualAccount,
        BigDecimal amount, String code, String content, Instant transferredAt, String rawJson) {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Null for money that goes out. */
    static SepayTransfer fromWebhook(JsonNode body) {
        if (!"in".equals(text(body, "transferType"))) return null;
        return new SepayTransfer(text(body, "id"), text(body, "referenceCode"), text(body, "accountNumber"),
                text(body, "subAccount"), money(body, "transferAmount"), text(body, "code"), text(body, "content"),
                time(text(body, "transactionDate")), body.toString());
    }

    static SepayTransfer fromApi(JsonNode row) {
        if (!"in".equals(text(row, "transfer_type"))) return null;
        return new SepayTransfer(text(row, "id"), text(row, "reference_number"), text(row, "account_number"),
                text(row, "va"), money(row, "amount_in"), text(row, "code"), text(row, "transaction_content"),
                time(text(row, "transaction_date")), row.toString());
    }

    /** The webhook numbers a transfer, the API gives it a UUID: what the bank says about it is the same in both. */
    String fingerprint() {
        String identity = referenceCode.isEmpty()
                ? "time|" + transferredAt + "|" + content : "reference|" + referenceCode;
        try {
            String all = accountNumber + "|" + amount.stripTrailingZeros().toPlainString() + "|" + identity;
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(all.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? "" : value.asText().trim();
    }

    private static BigDecimal money(JsonNode node, String field) {
        try {
            BigDecimal amount = new BigDecimal(text(node, field));
            if (amount.signum() > 0 && amount.precision() - amount.scale() <= 13) return amount;
        } catch (NumberFormatException invalid) {
            // Told below
        }
        throw new IllegalArgumentException("Invalid transfer amount");
    }

    private static Instant time(String value) {
        try {
            return LocalDateTime.parse(value, FORMAT).atZone(ZONE).toInstant();
        } catch (DateTimeException invalid) {
            return null;
        }
    }
}
