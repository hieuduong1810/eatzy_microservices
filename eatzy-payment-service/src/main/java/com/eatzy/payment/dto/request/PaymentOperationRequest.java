package com.eatzy.payment.dto.request;

import java.math.BigDecimal;
import java.util.List;
import lombok.Data;

/** Trusted order-service snapshot. This DTO must never be accepted on a public route. */
@Data
public class PaymentOperationRequest {
    private String action;
    private Long orderId;
    private Long customerId;
    private Long driverId;
    private Long restaurantOwnerId;
    private Long restaurantId;
    private BigDecimal amount;
    private String method;
    private BigDecimal driverEarning;
    private BigDecimal restaurantEarning;
    private BigDecimal subtotal;
    private BigDecimal deliveryFee;
    private BigDecimal discountAmount;
    private List<Long> voucherIds;
    private String ipAddress;
}
