package com.eatzy.payment.service;

import com.eatzy.payment.config.SepayConfiguration;
import com.eatzy.payment.domain.OrderPayment;
import com.eatzy.payment.dto.response.ResBankTransferPaymentDTO;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** The code of a payment, the QR of its transfer, and the signature of SePay. */
@Service
public class SepayIntentService {
    /** Without the letters and digits that look alike, for those who type the code by hand. */
    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    static final int CODE_LENGTH = 10;
    private static final long MAX_CLOCK_DIFFERENCE_SECONDS = 300;

    private final SepayConfiguration config;
    private final SecureRandom random = new SecureRandom();

    public SepayIntentService(SepayConfiguration config) { this.config = config; }

    public void initialize(OrderPayment payment) {
        requireConfiguration();
        // Banks transfer whole VND only
        try { payment.getAmount().longValueExact(); }
        catch (ArithmeticException fraction) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid transfer amount"); }
        payment.setProviderReference(newCode());
        payment.setExpiresAt(expiry(Instant.now()));
    }

    String newCode() {
        requireConfiguration();
        StringBuilder code = new StringBuilder(config.getCodePrefix());
        for (int i = 0; i < CODE_LENGTH; i++) code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        return code.toString();
    }

    Instant expiry(Instant start) { return start.plusSeconds(config.getExpiryMinutes() * 60L); }

    /** The bank may put its own words around the code, and SePay finds it only when its prefix is set up there. */
    public String findCode(SepayTransfer transfer) {
        Pattern pattern = Pattern.compile(Pattern.quote(config.getCodePrefix()) + "[" + ALPHABET + "]{" + CODE_LENGTH + "}",
                Pattern.CASE_INSENSITIVE);
        for (String text : new String[] {transfer.code(), transfer.content(), transfer.content().replaceAll("\\s+", "")}) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) return matcher.group().toUpperCase(java.util.Locale.ROOT);
        }
        return null;
    }

    public boolean isOurAccount(SepayTransfer transfer) {
        String ours = config.getAccountNumber();
        return ours != null && (ours.equalsIgnoreCase(transfer.accountNumber()) || ours.equalsIgnoreCase(transfer.virtualAccount()));
    }

    /** SePay signs "timestamp.body" with the bytes of the body as they were sent. */
    public void verify(byte[] body, String signature, String timestamp) {
        requireConfiguration();
        long sentAt;
        try { sentAt = Long.parseLong(timestamp == null ? "" : timestamp.trim()); }
        catch (NumberFormatException invalid) { throw unauthorized(); }
        if (Math.abs(Instant.now().getEpochSecond() - sentAt) > MAX_CLOCK_DIFFERENCE_SECONDS) throw unauthorized();
        byte[] expected = ("sha256=" + sign(config.getWebhookSecret(), sentAt, body)).getBytes(StandardCharsets.US_ASCII);
        byte[] received = (signature == null ? "" : signature.trim()).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, received)) throw unauthorized();
    }

    static String sign(String secret, long timestamp, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    ResBankTransferPaymentDTO.Transfer describe(String code, BigDecimal amount) {
        requireConfiguration();
        String prefix = config.getContentPrefix() == null ? "" : config.getContentPrefix().trim();
        String content = (prefix + " " + code).trim();
        String qr = config.getQrUrl() + "?acc=" + encode(config.getAccountNumber()) + "&bank=" + encode(config.getBankCode())
                + "&amount=" + whole(amount) + "&des=" + encode(content) + "&template=qronly";
        String bankName = config.getBankName() == null || config.getBankName().isBlank() ? config.getBankCode() : config.getBankName();
        return new ResBankTransferPaymentDTO.Transfer(config.getBankCode(), bankName, config.getAccountNumber(),
                config.getAccountName(), content, qr);
    }

    private static String whole(BigDecimal amount) { return Long.toString(amount.longValueExact()); }
    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"); }
    private void requireConfiguration() {
        if (!config.isConfigured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "SePay is not configured");
    }
    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid provider signature");
    }
}
