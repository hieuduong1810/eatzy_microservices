package com.eatzy.payment.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** A message in the name of VNPay that is not accepted, with the code VNPay knows for the reason. */
public class VNPayRejection extends ResponseStatusException {
    public static final String UNKNOWN_ORDER = "01";
    public static final String WRONG_AMOUNT = "04";
    public static final String WRONG_SIGNATURE = "97";
    public static final String OTHER = "99";

    private final String code;

    public VNPayRejection(String code, String message) {
        super(HttpStatus.BAD_REQUEST, message);
        this.code = code;
    }

    public String getCode() { return code; }
}
