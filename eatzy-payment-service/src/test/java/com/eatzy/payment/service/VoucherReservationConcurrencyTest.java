package com.eatzy.payment.service;

import com.eatzy.payment.domain.*;
import com.eatzy.payment.dto.request.PaymentOperationRequest;
import com.eatzy.payment.repository.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import static org.assertj.core.api.Assertions.*;

/** Forces both real transactions to establish their read views before contending for the voucher lock. */
@SpringJUnitConfig({PaymentParticipantIntegrationTest.Config.class, VoucherAdministrationIntegrationTest.Config.class})
class VoucherReservationConcurrencyTest {
    @Autowired PaymentParticipantService participant;
    @Autowired PaymentOperationRepository operations;
    @Autowired OrderPaymentRepository payments;
    @Autowired VoucherReservationRepository reservations;
    @Autowired VoucherRepository vouchers;
    @Autowired org.springframework.transaction.PlatformTransactionManager manager;
    @Autowired VoucherService administration;
    @BeforeEach void reset() { operations.deleteAll(); reservations.deleteAll(); payments.deleteAll(); vouchers.deleteAll(); }

    Voucher voucher(Integer stock, Integer limit) {
        return vouchers.saveAndFlush(Voucher.builder().code("SYNTHETIC-" + vouchers.count()).active(true)
                .discountType("FIXED").discountValue(new BigDecimal("5.00"))
                .totalQuantity(stock).remainingQuantity(stock).usageLimitPerUser(limit)
                .restaurantIds(new ArrayList<>(List.of(2L))).build());
    }
    PaymentOperationRequest request(long order, long customer, List<Long> ids) {
        var r = new PaymentOperationRequest(); r.setOrderId(order); r.setCustomerId(customer); r.setRestaurantId(2L);
        r.setMethod("COD"); r.setAction("INITIATE"); r.setSubtotal(new BigDecimal("100")); r.setDeliveryFee(new BigDecimal("10"));
        var discount = new BigDecimal("5").multiply(BigDecimal.valueOf(ids.size()));
        r.setDiscountAmount(discount); r.setAmount(new BigDecimal("110").subtract(discount)); r.setVoucherIds(ids); return r;
    }
    List<Map<String, Object>> race(PaymentOperationRequest a, PaymentOperationRequest b) throws Exception {
        var gate = new CyclicBarrier(2); var visits = new AtomicInteger();
        // Intercept the real Spring Data query proxy; Mockito cannot call an abstract query method.
        assertThat(vouchers).isInstanceOf(org.springframework.aop.framework.Advised.class);
        var advised = (org.springframework.aop.framework.Advised) vouchers;
        org.aopalliance.intercept.MethodInterceptor advice = call -> {
            if (call.getMethod().getName().equals("findLockedById") && visits.incrementAndGet() <= 2)
                gate.await(10, TimeUnit.SECONDS);
            return call.proceed();
        };
        advised.addAdvice(0, advice);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> participant.execute("order:" + a.getOrderId() + ":initiate", a));
            var second = pool.submit(() -> participant.execute("order:" + b.getOrderId() + ":initiate", b));
            return List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            try {
                if (!pool.awaitTermination(15, TimeUnit.SECONDS)) throw new IllegalStateException("Fixture workers did not stop");
            } finally { advised.removeAdvice(advice); }
        }
    }
    @Test void sameCustomerCannotConsumePerUserLimitTwiceEvenWithUnlimitedGlobalStock() throws Exception {
        var v = voucher(null, 1);
        var results = race(request(101, 1, List.of(v.getId())), request(102, 1, List.of(v.getId())));
        assertThat(results.stream().filter(r -> Boolean.TRUE.equals(r.get("success"))).count()).isOne();
        assertThat(reservations.countByVoucherIdAndCustomerIdAndActiveTrue(v.getId(), 1L)).isOne();
    }
    @Test void lastGlobalUnitCanOnlyBeReservedByOneCustomer() throws Exception {
        var v = voucher(1, null);
        var results = race(request(101, 1, List.of(v.getId())), request(102, 2, List.of(v.getId())));
        assertThat(results.stream().filter(r -> Boolean.TRUE.equals(r.get("success"))).count()).isOne();
        assertThat(vouchers.findById(v.getId()).orElseThrow().getRemainingQuantity()).isZero();
        assertThat(reservations.count()).isOne();
    }
    @Test void inverseVoucherInputOrderDoesNotDeadlockOrPartiallyConsumeStock() throws Exception {
        var a = voucher(1, null); var b = voucher(1, null);
        var results = race(request(101, 1, List.of(a.getId(), b.getId())), request(102, 2, List.of(b.getId(), a.getId())));
        assertThat(results.stream().filter(r -> Boolean.TRUE.equals(r.get("success"))).count()).isOne();
        assertThat(reservations.count()).isEqualTo(2);
        assertThat(vouchers.findById(a.getId()).orElseThrow().getRemainingQuantity()).isZero();
        assertThat(vouchers.findById(b.getId()).orElseThrow().getRemainingQuantity()).isZero();
    }
    @Test void callerSnapshotAndRollbackCannotUndoAnAcceptedIndependentCommand() {
        var v = voucher(null, 1);
        var caller = new org.springframework.transaction.support.TransactionTemplate(manager);
        caller.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        caller.execute(status -> {
            assertThat(reservations.count()).isZero();
            var first = request(101, 1, List.of(v.getId()));
            var second = request(102, 1, List.of(v.getId()));
            assertThat(participant.execute("order:101:initiate", first).get("success")).isEqualTo(true);
            assertThat(participant.execute("order:102:initiate", second).get("success")).isEqualTo(false);
            status.setRollbackOnly(); return null;
        });
        assertThat(reservations.countByVoucherIdAndCustomerIdAndActiveTrue(v.getId(), 1L)).isOne();
        assertThat(operations.count()).isEqualTo(2);
    }
    @Test void concurrentDuplicateCodeCreatesOnlyOneVoucherAndNeverOverwritesItsStock() throws Exception {
        var gate = new CyclicBarrier(2);
        var advised = (org.springframework.aop.framework.Advised) vouchers;
        org.aopalliance.intercept.MethodInterceptor advice = call -> {
            Object result = call.proceed();
            if (call.getMethod().getName().equals("existsByCode")) gate.await(10, TimeUnit.SECONDS);
            return result;
        };
        advised.addAdvice(0, advice);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Boolean> create = () -> {
            try {
                administration.createVoucher(Voucher.builder().code("SYNTHETIC-DUPLICATE").discountType("FIXED")
                        .discountValue(new BigDecimal("5")).totalQuantity(10).build());
                return true;
            } catch (org.springframework.dao.DataIntegrityViolationException | org.springframework.dao.PessimisticLockingFailureException conflict) {
                return false;
            }
        };
        try {
            var a = pool.submit(create); var b = pool.submit(create);
            assertThat(List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
        } finally {
            pool.shutdownNow();
            try { if (!pool.awaitTermination(15, TimeUnit.SECONDS)) throw new IllegalStateException("Fixture workers did not stop"); }
            finally { advised.removeAdvice(advice); }
        }
        assertThat(vouchers.count()).isOne();
        assertThat(vouchers.findByCode("SYNTHETIC-DUPLICATE").orElseThrow().getRemainingQuantity()).isEqualTo(10);
    }
}
