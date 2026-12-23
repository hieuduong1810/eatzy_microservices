package com.eatzy.payment.service;

import com.eatzy.payment.domain.Voucher;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.assertj.core.api.Assertions.*;

class VoucherDiscountPolicyTest {
    static final Instant NOW = Instant.parse("2030-01-02T00:00:00Z");
    Voucher voucher(String type, String value) { return Voucher.builder().active(true).discountType(type).discountValue(new BigDecimal(value)).build(); }
    @ParameterizedTest @CsvSource({"FIXED,200,100,50,100", "PERCENTAGE,50,100,50,50", "PERCENTAGE,33.33,10.05,50,3.35",
            "FREESHIP,200,10,50,50", "FREESHIP,0,10,50,0", "FREESHIP,20,0,50,20", "FIXED,200,0,50,0"})
    void discountCapsEachTypeAgainstItsOwnCharge(String type, String value, String subtotal, String delivery, String expected) {
        assertThat(VoucherDiscountPolicy.discount(List.of(voucher(type, value)), new BigDecimal(subtotal), new BigDecimal(delivery)))
                .isEqualByComparingTo(expected);
    }
    @Test void combinedFoodAndShippingNeverSpillAcrossChargesOrDependOnInputOrder() {
        var food = voucher("FIXED", "200"); var shipping = voucher("FREESHIP", "200");
        for (var selected : List.of(List.of(food, shipping), List.of(shipping, food), List.of(food, food, shipping, shipping)))
            assertThat(VoucherDiscountPolicy.discount(selected, new BigDecimal("10"), new BigDecimal("50"))).isEqualByComparingTo("60");
    }
    @Test void percentageCapIsAppliedBeforeCombiningFoodDiscounts() {
        var percent = voucher("PERCENTAGE", "50"); percent.setMaxDiscountAmount(new BigDecimal("10"));
        assertThat(VoucherDiscountPolicy.discount(List.of(percent, voucher("FIXED", "5")), new BigDecimal("100"), new BigDecimal("50")))
                .isEqualByComparingTo("15");
    }
    @Test void optionalDatesUnlimitedStockAndPerUserLimitHaveTheSameEligibilityRules() {
        var v = voucher("FIXED", "5");
        assertThat(VoucherDiscountPolicy.eligible(v, 2L, BigDecimal.TEN, null, 0, NOW)).isTrue();
        v.setStartDate(NOW); v.setEndDate(NOW);
        assertThat(VoucherDiscountPolicy.eligible(v, 2L, BigDecimal.TEN, 1L, 0, NOW)).isTrue();
        v.setUsageLimitPerUser(1);
        assertThat(VoucherDiscountPolicy.eligible(v, 2L, BigDecimal.TEN, null, 0, NOW)).isFalse();
        assertThat(VoucherDiscountPolicy.eligible(v, 2L, BigDecimal.TEN, 1L, 1, NOW)).isFalse();
        assertThat(VoucherDiscountPolicy.eligible(v, 2L, BigDecimal.TEN, 1L, 0, NOW)).isTrue();
    }
    @Test void scopeDateActivityMinimumAndStockAreAllRequired() {
        var v = voucher("FIXED", "5"); v.setRestaurantIds(List.of(2L));
        assertThat(VoucherDiscountPolicy.eligible(v, 3L, BigDecimal.TEN, 1L, 0, NOW)).isFalse();
        v.setStartDate(NOW.plusSeconds(1)); assertThat(VoucherDiscountPolicy.eligible(v, 2L, BigDecimal.TEN, 1L, 0, NOW)).isFalse();
        v.setStartDate(null); v.setEndDate(NOW.minusSeconds(1)); assertThat(VoucherDiscountPolicy.eligible(v, 2L, BigDecimal.TEN, 1L, 0, NOW)).isFalse();
        v.setEndDate(null); v.setMinOrderValue(new BigDecimal("11")); assertThat(VoucherDiscountPolicy.eligible(v, 2L, BigDecimal.TEN, 1L, 0, NOW)).isFalse();
        v.setMinOrderValue(null); v.setRemainingQuantity(0); assertThat(VoucherDiscountPolicy.eligible(v, 2L, BigDecimal.TEN, 1L, 0, NOW)).isFalse();
        v.setRemainingQuantity(null); v.setActive(false); assertThat(VoucherDiscountPolicy.eligible(v, 2L, BigDecimal.TEN, 1L, 0, NOW)).isFalse();
    }
    @ParameterizedTest @CsvSource({"FIXED,-1", "FIXED,0.001", "PERCENTAGE,101", "FIXED,100000000", "UNKNOWN,5"})
    void invalidPersistedPoliciesCannotIssueDiscount(String type, String amount) {
        assertThat(VoucherDiscountPolicy.eligible(voucher(type, amount), 2L, BigDecimal.TEN, 1L, 0, NOW)).isFalse();
    }
}
