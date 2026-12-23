package com.eatzy.payment.service;

import com.eatzy.payment.config.VNPayConfiguration;
import com.eatzy.payment.domain.*;
import com.eatzy.payment.dto.request.PaymentOperationRequest;
import com.eatzy.payment.repository.*;
import com.eatzy.payment.util.VNPayUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

/** Real local payment DB, ledger, wallet locks, idempotency and voucher transactions. No real provider traffic. */
@SpringJUnitConfig(PaymentParticipantIntegrationTest.Config.class)
class PaymentParticipantIntegrationTest {
    @Autowired PaymentParticipantService participant;
    @Autowired WalletRepository wallets;
    @Autowired WalletTransactionRepository ledger;
    @Autowired PaymentOperationRepository operations;
    @Autowired OrderPaymentRepository payments;
    @Autowired VoucherRepository vouchers;
    @Autowired VoucherReservationRepository reservations;

    @BeforeEach void setup() {
        ledger.deleteAll();operations.deleteAll();reservations.deleteAll();payments.deleteAll();vouchers.deleteAll();wallets.deleteAll();
        for(long id:List.of(1L,7L,3L,99L)) wallets.saveAndFlush(Wallet.builder().userId(id)
                .balance(new BigDecimal(id==99?"2000":"1000")).build());
    }
    PaymentOperationRequest request(String action,String method) {
        var r=new PaymentOperationRequest();r.setOrderId(10L);r.setCustomerId(1L);r.setRestaurantId(2L);
        r.setDriverId(7L);r.setRestaurantOwnerId(3L);r.setAction(action);r.setMethod(method);
        r.setAmount(new BigDecimal("110.00"));r.setSubtotal(new BigDecimal("100"));r.setDeliveryFee(new BigDecimal("10"));
        r.setDiscountAmount(BigDecimal.ZERO);r.setDriverEarning(new BigDecimal("8"));r.setRestaurantEarning(new BigDecimal("80"));
        r.setVoucherIds(List.of());r.setIpAddress("127.0.0.1");return r;
    }
    Map<String,Object> execute(String action,String method) { return participant.execute("order:10:"+action.toLowerCase(Locale.ROOT),request(action,method)); }
    BigDecimal balance(long user) { return wallets.findByUserId(user).orElseThrow().getBalance(); }

    @Test void lostResponseReplayDoesNotChargeTwiceAndStoredResultIsComplete() {
        var first=execute("INITIATE","WALLET");var replay=execute("INITIATE","WALLET");
        assertThat(first.get("status")).isEqualTo("PAID");assertThat(replay.get("success")).isEqualTo(true);
        assertThat(balance(1)).isEqualByComparingTo("890");assertThat(balance(99)).isEqualByComparingTo("2110");
        assertThat(ledger.count()).isEqualTo(2);assertThat(operations.count()).isOne();
    }
    @Test void conflictingOperationPayloadCannotReuseAnAcceptedKey() {
        execute("INITIATE","WALLET");var changed=request("INITIATE","WALLET");changed.setAmount(new BigDecimal("120"));
        assertThatThrownBy(()->participant.execute("order:10:initiate",changed)).hasMessageContaining("409");
        assertThat(balance(1)).isEqualByComparingTo("890");assertThat(ledger.count()).isEqualTo(2);
    }
    @Test void moneyScaleDoesNotChangeTheIdempotencyFingerprint() {
        execute("INITIATE","WALLET");var same=request("INITIATE","WALLET");same.setAmount(new BigDecimal("110"));
        assertThat(participant.execute("order:10:initiate",same).get("success")).isEqualTo(true);assertThat(ledger.count()).isEqualTo(2);
    }
    @Test void concurrentDuplicateCommandsHaveOneFinancialEffect() throws Exception {
        var pool=Executors.newFixedThreadPool(4);var go=new CountDownLatch(1);
        try {
            List<Future<Map<String,Object>>> result=new ArrayList<>();
            for(int i=0;i<4;i++) result.add(pool.submit(()->{go.await();return execute("INITIATE","WALLET");}));
            go.countDown();for(var future:result)assertThat(future.get(20,TimeUnit.SECONDS).get("success")).isEqualTo(true);
            assertThat(balance(1)).isEqualByComparingTo("890");assertThat(ledger.count()).isEqualTo(2);
        } finally {pool.shutdownNow();}
    }
    @Test void cancellationTombstonePreventsALateCapture() {
        execute("CANCEL","WALLET");assertThat(execute("INITIATE","WALLET").get("success")).isEqualTo(false);
        assertThat(balance(1)).isEqualByComparingTo("1000");assertThat(ledger.count()).isZero();
    }
    @Test void refundReplaysUseOriginalStoredAmountOnlyOnce() {
        execute("INITIATE","WALLET");execute("CANCEL","WALLET");execute("CANCEL","WALLET");
        assertThat(balance(1)).isEqualByComparingTo("1000");assertThat(balance(99)).isEqualByComparingTo("2000");
        assertThat(ledger.count()).isEqualTo(4);assertThat(participant.status(10L).get("status")).isEqualTo("REFUNDED");
    }
    @Test void codCancelReturnsHeldDriverFunds() {
        execute("INITIATE","COD");execute("COD_COLLECT","COD");assertThat(balance(7)).isEqualByComparingTo("890");
        execute("CANCEL","COD");execute("CANCEL","COD");assertThat(balance(7)).isEqualByComparingTo("1000");
        assertThat(balance(99)).isEqualByComparingTo("2000");
    }
    @Test void settlementIsAtomicConservesMoneyAndDeduplicates() {
        execute("INITIATE","WALLET");execute("SETTLE","WALLET");execute("SETTLE","WALLET");
        assertThat(balance(99)).isEqualByComparingTo("2022");assertThat(balance(7)).isEqualByComparingTo("1008");
        assertThat(balance(3)).isEqualByComparingTo("1080");assertThat(balance(1).add(balance(99)).add(balance(7)).add(balance(3))).isEqualByComparingTo("5000");
        assertThat(ledger.count()).isEqualTo(5);
    }
    @Test void unpaidIntentCannotBeSettled() {
        execute("INITIATE","COD");assertThat(execute("SETTLE","COD").get("success")).isEqualTo(false);
        assertThat(ledger.count()).isZero();
    }
    @Test void voucherReservationRollsBackWhenFundsAreInsufficient() {
        var voucher=new Voucher();voucher.setCode("test-only");voucher.setActive(true);voucher.setDiscountType("FIXED");
        voucher.setDiscountValue(new BigDecimal("5"));voucher.setRemainingQuantity(1);voucher.setUsageLimitPerUser(1);vouchers.saveAndFlush(voucher);
        var req=request("INITIATE","WALLET");req.setSubtotal(new BigDecimal("1995"));req.setAmount(new BigDecimal("2000"));req.setVoucherIds(List.of(voucher.getId()));req.setDiscountAmount(new BigDecimal("5"));
        assertThat(participant.execute("order:10:initiate",req).get("success")).isEqualTo(false);
        assertThat(vouchers.findById(voucher.getId()).orElseThrow().getRemainingQuantity()).isOne();
        assertThat(reservations.count()).isZero();assertThat(ledger.count()).isZero();
    }
    Map<String,String> callback(String amount) {
        var intent=payments.findById(10L).orElseThrow();var fields=new TreeMap<String,String>();
        fields.put("vnp_TmnCode","TESTMERCHANT");fields.put("vnp_TxnRef",intent.getProviderReference());fields.put("vnp_Amount",amount);
        fields.put("vnp_ResponseCode","00");fields.put("vnp_TransactionStatus","00");fields.put("vnp_TransactionNo","test-transaction-1");
        fields.put("vnp_PayDate",DateTimeFormatter.ofPattern("yyyyMMddHHmmss").format(Instant.now().atZone(ZoneId.of("Asia/Ho_Chi_Minh"))));
        fields.put("vnp_SecureHash",VNPayUtil.hmacSHA512("synthetic-test-signing-key",VNPayIntentService.canonical(fields)));return fields;
    }
    @Test void providerCallbackRequiresMatchingAmountAndSignature() {
        execute("INITIATE","VNPAY");assertThatThrownBy(()->participant.providerCallback(callback("11100"))).hasMessageContaining("amount");
        var forged=callback("11000");forged.put("vnp_SecureHash","0".repeat(128));
        assertThatThrownBy(()->participant.providerCallback(forged)).hasMessageContaining("signature");assertThat(ledger.count()).isZero();
    }
    @Test void duplicateProviderCallbackCreditsTreasuryOnce() {
        execute("INITIATE","VNPAY");var receipt=callback("11000");participant.providerCallback(receipt);participant.providerCallback(receipt);
        assertThat(balance(99)).isEqualByComparingTo("2110");assertThat(ledger.count()).isOne();
        assertThat(participant.status(10L).get("status")).isEqualTo("PAID");
    }
    @Test void providerSuccessAfterCancellationIsCreditedThenCompensatedOnce() {
        execute("INITIATE","VNPAY");execute("CANCEL","VNPAY");var receipt=callback("11000");
        participant.providerCallback(receipt);participant.providerCallback(receipt);
        assertThat(balance(99)).isEqualByComparingTo("2000");assertThat(balance(1)).isEqualByComparingTo("1110");
        assertThat(participant.status(10L).get("status")).isEqualTo("REFUNDED");assertThat(ledger.count()).isEqualTo(3);
    }

    @Configuration @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses=WalletRepository.class)
    static class Config {
        @Bean DataSource dataSource() {
            if("true".equals(System.getenv("EATZY_AUDIT_MARIADB"))) return new DriverManagerDataSource("jdbc:mariadb://127.0.0.1:13317/eatzy_audit","audit","audit-local-only"); return new DriverManagerDataSource("jdbc:h2:mem:participant;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000","sa",""); }
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var f=new LocalContainerEntityManagerFactoryBean();f.setDataSource(ds);f.setPackagesToScan("com.eatzy.payment.domain");
            f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());f.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","create-drop"));return f;
        }
        @Bean PlatformTransactionManager transactionManager(EntityManagerFactory emf) { return new JpaTransactionManager(emf); }
        @Bean VNPayIntentService provider() {
            var c=new VNPayConfiguration();c.setUrl("https://sandbox.example.test/pay");c.setTmnCode("TESTMERCHANT");
            c.setHashSecret("synthetic-test-signing-key");c.setReturnUrl("https://example.test/return");return new VNPayIntentService(c);
        }
        @Bean PaymentParticipantService participant(PaymentOperationRepository ops,OrderPaymentRepository payments,
                WalletRepository wallets,WalletTransactionRepository ledger,VoucherRepository vouchers,VoucherReservationRepository reservations,
                VNPayIntentService provider,PlatformTransactionManager manager,EntityManagerFactory emf) {
            return new PaymentParticipantService(ops,payments,wallets,ledger,vouchers,reservations,provider,
                    new ObjectMapper().findAndRegisterModules(),manager,SharedEntityManagerCreator.createSharedEntityManager(emf),"99");
        }
    }
}
