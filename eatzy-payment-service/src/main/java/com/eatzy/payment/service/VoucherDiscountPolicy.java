package com.eatzy.payment.service;

import com.eatzy.payment.domain.Voucher;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

/** Shared quote/reservation rules. Food discounts never spend shipping and shipping never spends food. */
public final class VoucherDiscountPolicy {
    private VoucherDiscountPolicy() {}
    public static boolean money(BigDecimal value, BigDecimal maximum) {
        return value != null && value.signum() >= 0 && value.compareTo(maximum) <= 0
                && value.stripTrailingZeros().scale() <= 2;
    }
    public static void validateOrderAmounts(BigDecimal subtotal, BigDecimal delivery) {
        var max = new BigDecimal("9999999999999.99");
        if (!money(subtotal, max) || !money(delivery, max)) throw new IllegalArgumentException("Invalid quote amounts");
    }
    public static boolean eligible(Voucher v, Long restaurant, BigDecimal subtotal, Long customer, long usage, Instant now) {
        var max = new BigDecimal("99999999.99");
        if (v == null || !Boolean.TRUE.equals(v.getActive()) || v.getDiscountType() == null
                || !Set.of("FIXED", "PERCENTAGE", "FREESHIP").contains(v.getDiscountType().toUpperCase(Locale.ROOT))
                || !money(v.getDiscountValue(), max)
                || ("PERCENTAGE".equalsIgnoreCase(v.getDiscountType()) && v.getDiscountValue().compareTo(new BigDecimal("100")) > 0)
                || v.getMinOrderValue() != null && !money(v.getMinOrderValue(), max)
                || v.getMaxDiscountAmount() != null && !money(v.getMaxDiscountAmount(), max)
                || v.getStartDate() != null && now.isBefore(v.getStartDate())
                || v.getEndDate() != null && now.isAfter(v.getEndDate())
                || v.getStartDate() != null && v.getEndDate() != null && v.getStartDate().isAfter(v.getEndDate())
                || v.getRemainingQuantity() != null && v.getRemainingQuantity() <= 0
                || v.getMinOrderValue() != null && subtotal.compareTo(v.getMinOrderValue()) < 0)
            return false;
        if (v.getRestaurantIds() != null && !v.getRestaurantIds().isEmpty()
                && !v.getRestaurantIds().contains(restaurant)) return false;
        if (!inTimeWindow(v, now)) return false;
        return v.getUsageLimitPerUser() == null || v.getUsageLimitPerUser() > 0
                && customer != null && customer > 0 && usage >= 0 && usage < v.getUsageLimitPerUser();
    }
    /** Khung giờ và thứ áp dụng (giờ Việt Nam); không khai thì áp dụng cả ngày. */
    static boolean inTimeWindow(Voucher v, Instant now) {
        if (v.getStartHour() == null || v.getEndHour() == null) return true;
        java.time.ZonedDateTime vn = now.atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        int h = vn.getHour();
        boolean inside = v.getStartHour() <= v.getEndHour()
                ? h >= v.getStartHour() && h < v.getEndHour()
                : h >= v.getStartHour() || h < v.getEndHour();
        if (!inside) return false;
        String days = v.getDaysOfWeek();
        return days == null || days.isBlank()
                || java.util.Arrays.asList(days.split(",")).contains(String.valueOf(vn.getDayOfWeek().getValue()));
    }
    public static BigDecimal discount(List<Voucher> vouchers, BigDecimal subtotal, BigDecimal delivery) {
        validateOrderAmounts(subtotal, delivery);
        BigDecimal food = BigDecimal.ZERO, shipping = BigDecimal.ZERO;
        for (Voucher v : vouchers) {
            BigDecimal value = v.getDiscountValue();
            switch (v.getDiscountType().toUpperCase(Locale.ROOT)) {
                case "FIXED" -> food = food.add(value);
                case "PERCENTAGE" -> {
                    BigDecimal part = subtotal.multiply(value).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
                    if (v.getMaxDiscountAmount() != null) part = part.min(v.getMaxDiscountAmount());
                    food = food.add(part);
                }
                case "FREESHIP" -> shipping = shipping.add(delivery.min(value));
                default -> throw new IllegalArgumentException("Unsupported voucher discount type");
            }
        }
        return food.min(subtotal).add(shipping.min(delivery)).setScale(2, RoundingMode.UNNECESSARY);
    }
}
