package com.eatzy.payment.service;

import com.eatzy.payment.domain.*;
import com.eatzy.payment.dto.request.PaymentOperationRequest;
import com.eatzy.payment.repository.*;
import com.eatzy.payment.designpattern.adapter.*;
import com.eatzy.payment.designpattern.strategy.PaymentStrategyFactory;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

@SpringJUnitConfig({PaymentParticipantIntegrationTest.Config.class, VoucherAdministrationIntegrationTest.Config.class,
        VoucherCheckoutIntegrationTest.Config.class})
class VoucherCheckoutIntegrationTest {
    @Configuration static class Config {
        @Bean PaymentService quote(VoucherService vouchers) {
            return new PaymentService(mock(WalletService.class), mock(WalletTransactionService.class), vouchers,
                    mock(AuthServiceClient.class), mock(OrderServiceClient.class), mock(PaymentStrategyFactory.class), mock(SystemConfigServiceClient.class));
        }
    }
    @Autowired VoucherRepository vouchers;
    @Autowired VoucherReservationRepository reservations;
    @Autowired WalletRepository wallets;
    @Autowired WalletTransactionRepository ledger;
    @Autowired PaymentOperationRepository operations;
    @Autowired OrderPaymentRepository payments;
    @Autowired PaymentParticipantService participant;
    @Autowired VoucherService administration;
    @Autowired PaymentService quote;
    @BeforeEach void reset() {
        ledger.deleteAll(); operations.deleteAll(); reservations.deleteAll(); payments.deleteAll(); vouchers.deleteAll(); wallets.deleteAll();
        for (long id : List.of(1L, 7L, 3L, 99L)) wallets.saveAndFlush(Wallet.builder().userId(id)
                .balance(new BigDecimal(id == 99 ? "2000" : "1000")).build());
    }
    Voucher voucher(String type, String value) {
        return vouchers.saveAndFlush(Voucher.builder().code("SYNTHETIC-" + vouchers.count()).active(true)
                .discountType(type).discountValue(new BigDecimal(value)).totalQuantity(1).remainingQuantity(1)
                .usageLimitPerUser(1).restaurantIds(new ArrayList<>(List.of(2L))).build());
    }
    PaymentOperationRequest request(long order, String action, String method, List<Long> ids, BigDecimal discount) {
        var r = new PaymentOperationRequest(); r.setOrderId(order); r.setAction(action); r.setMethod(method);
        r.setCustomerId(1L); r.setRestaurantId(2L); r.setDriverId(7L); r.setRestaurantOwnerId(3L);
        r.setSubtotal(new BigDecimal("10")); r.setDeliveryFee(new BigDecimal("50")); r.setDiscountAmount(discount);
        r.setAmount(new BigDecimal("60").subtract(discount)); r.setVoucherIds(ids);
        r.setDriverEarning(new BigDecimal("8")); r.setRestaurantEarning(new BigDecimal("8")); return r;
    }
    Map<String, Object> execute(PaymentOperationRequest r) {
        return participant.execute("order:" + r.getOrderId() + ":" + r.getAction().toLowerCase(Locale.ROOT), r);
    }
    BigDecimal balance(long id) { return wallets.findByUserId(id).orElseThrow().getBalance(); }
    @ParameterizedTest @CsvSource({"FIXED,200,10", "PERCENTAGE,50,5", "FREESHIP,200,50"})
    void actualQuoteAndCaptureAgreeForEveryDiscountType(String type, String value, String expected) {
        var v = voucher(type, value); var ids = List.of(v.getId());
        var discount = quote.calculateVoucherDiscount(ids, BigDecimal.TEN, 2L, 1L, new BigDecimal("50"));
        assertThat(discount).isEqualByComparingTo(expected);
        var r = request(10, "INITIATE", "WALLET", ids, discount);
        assertThat(execute(r).get("success")).isEqualTo(true); assertThat(execute(r).get("success")).isEqualTo(true);
        assertThat(balance(1)).isEqualByComparingTo(new BigDecimal("1000").subtract(r.getAmount()));
        assertThat(reservations.count()).isOne(); assertThat(vouchers.findById(v.getId()).orElseThrow().getRemainingQuantity()).isZero();
        assertThat(quote.calculateVoucherDiscount(ids, BigDecimal.TEN, 2L, 1L, new BigDecimal("50"))).isZero();
    }
    @ParameterizedTest @ValueSource(strings = {"COD", "WALLET"})
    void fullyDiscountedOrderIsRejectedBeforeCaptureAsRequiredByTheOrderContract(String method) {
        var food = voucher("FIXED", "200"); var shipping = voucher("FREESHIP", "200"); var ids = List.of(food.getId(), shipping.getId());
        var discount = quote.calculateVoucherDiscount(ids, BigDecimal.TEN, 2L, 1L, new BigDecimal("50"));
        assertThat(discount).isEqualByComparingTo("60");
        assertThat(execute(request(10, "INITIATE", method, ids, discount)).get("success")).isEqualTo(false);
        assertThat(ledger.count()).isZero();
        assertThat(reservations.count()).isZero();
        assertThat(vouchers.findById(food.getId()).orElseThrow().getRemainingQuantity()).isOne();
        assertThat(vouchers.findById(shipping.getId()).orElseThrow().getRemainingQuantity()).isOne();
        assertThat(balance(1)).isEqualByComparingTo("1000"); assertThat(balance(99)).isEqualByComparingTo("2000");
        assertThat(balance(7)).isEqualByComparingTo("1000"); assertThat(balance(3)).isEqualByComparingTo("1000");
        assertThat(balance(1).add(balance(99)).add(balance(7)).add(balance(3))).isEqualByComparingTo("5000");
    }
    @ParameterizedTest @ValueSource(strings = {"COD", "WALLET"})
    void cancelRestoresStockAndUsageOnceAndPermitsAnotherOrder(String method) {
        var v = voucher("FIXED", "5"); var ids = List.of(v.getId()); var discount = new BigDecimal("5");
        execute(request(10, "INITIATE", method, ids, discount));
        execute(request(10, "CANCEL", method, ids, discount)); execute(request(10, "CANCEL", method, ids, discount));
        assertThat(vouchers.findById(v.getId()).orElseThrow().getRemainingQuantity()).isOne();
        assertThat(reservations.countByVoucherIdAndCustomerIdAndActiveTrue(v.getId(), 1L)).isZero();
        assertThat(balance(1)).isEqualByComparingTo("1000");
        assertThat(execute(request(11, "INITIATE", method, ids, discount)).get("success")).isEqualTo(true);
    }
    @Test void oneInvalidVoucherRollsBackTheWholeSelection() {
        var a = voucher("FIXED", "5"); var expired = voucher("FIXED", "5");
        expired.setEndDate(Instant.now().minusSeconds(60)); vouchers.saveAndFlush(expired);
        assertThat(execute(request(10, "INITIATE", "WALLET", List.of(a.getId(), expired.getId()), BigDecimal.TEN)).get("success")).isEqualTo(false);
        assertThat(vouchers.findById(a.getId()).orElseThrow().getRemainingQuantity()).isOne();
        assertThat(reservations.count()).isZero(); assertThat(ledger.count()).isZero(); assertThat(balance(1)).isEqualByComparingTo("1000");
    }
    @Test void wrongRestaurantQuoteAndCaptureBothRefuseTheVoucher() {
        var v = voucher("FIXED", "5"); var ids = List.of(v.getId());
        assertThat(quote.calculateVoucherDiscount(ids, BigDecimal.TEN, 3L, 1L, new BigDecimal("50"))).isZero();
        var r = request(10, "INITIATE", "COD", ids, new BigDecimal("5")); r.setRestaurantId(3L);
        assertThat(execute(r).get("success")).isEqualTo(false);
        assertThat(vouchers.findById(v.getId()).orElseThrow().getRemainingQuantity()).isOne();
        assertThat(reservations.count()).isZero();
    }
    @Test void policyChangedAfterQuoteDoesNotConsumeStockOrDebitMoney() throws Exception {
        var v = voucher("FIXED", "5"); var patch = new Voucher(); patch.setId(v.getId()); patch.setActive(null);
        patch.setDiscountValue(new BigDecimal("6")); administration.updateVoucher(patch);
        assertThat(execute(request(10, "INITIATE", "WALLET", List.of(v.getId()), new BigDecimal("5"))).get("success")).isEqualTo(false);
        assertThat(reservations.count()).isZero(); assertThat(ledger.count()).isZero();
        assertThat(vouchers.findById(v.getId()).orElseThrow().getRemainingQuantity()).isOne();
    }
    @Test void forgedPayableAmountCannotBeAcceptedWithOrWithoutVouchers() {
        var v = voucher("FIXED", "5");
        for (var ids : List.of(List.<Long>of(), List.of(v.getId()))) {
            var r = request(ids.isEmpty() ? 10 : 11, "INITIATE", "WALLET", ids, ids.isEmpty() ? BigDecimal.ZERO : new BigDecimal("5"));
            r.setAmount(BigDecimal.ONE); assertThat(execute(r).get("success")).isEqualTo(false);
        }
        assertThat(reservations.count()).isZero(); assertThat(ledger.count()).isZero();
    }
    @Test void duplicateVoucherIdsAreNormalizedAcrossQuoteAndCapture() {
        var v = voucher("FIXED", "5"); var ids = List.of(v.getId(), v.getId());
        var discount = quote.calculateVoucherDiscount(ids, BigDecimal.TEN, 2L, 1L, new BigDecimal("50"));
        assertThat(discount).isEqualByComparingTo("5");
        assertThat(execute(request(10, "INITIATE", "COD", ids, discount)).get("success")).isEqualTo(true);
        assertThat(reservations.count()).isOne();
    }
}
