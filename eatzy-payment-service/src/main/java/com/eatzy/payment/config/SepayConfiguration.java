package com.eatzy.payment.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** The bank account that is linked to SePay. Everything secret comes from the environment only. */
@Configuration
@ConfigurationProperties(prefix = "sepay")
@Getter @Setter
public class SepayConfiguration {
    /** What customers transfer to: the account, or the virtual account where the bank asks for one. */
    private String accountNumber;
    private String accountName;
    /** Short code of the bank as VietQR knows it, such as MB, ACB or ICB. */
    private String bankCode;
    private String bankName;
    /** 2 to 5 letters, the same as in "Cấu trúc mã thanh toán" of SePay. */
    private String codePrefix = "EATZY";
    /** Has to stand in the content for some banks: SEVQR for VietinBank, TKP and its number for a virtual account. */
    private String contentPrefix = "";
    private String webhookSecret;
    /** Only for the reconciliation. Without it only the webhook tells of payments. */
    private String apiToken;
    private String apiUrl = "https://userapi.sepay.vn/v2/transactions";
    private String qrUrl = "https://vietqr.app/img";
    private int expiryMinutes = 15;

    public boolean isConfigured() {
        return filled(accountNumber) && filled(accountName) && filled(bankCode) && filled(webhookSecret)
                && codePrefix != null && codePrefix.matches("[A-Z]{2,5}");
    }

    public boolean canReconcile() { return isConfigured() && filled(apiToken); }

    private static boolean filled(String value) { return value != null && !value.isBlank(); }
}
