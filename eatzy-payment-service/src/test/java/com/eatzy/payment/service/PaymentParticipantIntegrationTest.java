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
    @Autowired BankTransferRepository transfers;
    @Autowired BankTransferService bank;
    @Autowired SepayIntentService sepay;
    @Autowired WalletTopUpRepository topUpRows;
    @Autowired WalletTopUpService topUps;

    @BeforeEach void setup() {
        transfers.deleteAll();topUpRows.deleteAll();ledger.deleteAll();operations.deleteAll();reservations.deleteAll();payments.deleteAll();vouchers.deleteAll();wallets.deleteAll();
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

    // ---- bank transfers through SePay
    String code() { return payments.findById(10L).orElseThrow().getProviderReference(); }
    byte[] transfer(long id,long amount,String content,String reference) {
        return ("{\"id\":"+id+",\"gateway\":\"MBBank\",\"transactionDate\":\"2026-12-30 10:00:00\",\"accountNumber\":\"0000000001\",\"subAccount\":null,"
                +"\"code\":null,\"content\":\""+content+"\",\"transferType\":\"in\",\"description\":\"\",\"transferAmount\":"+amount
                +",\"accumulated\":0,\"referenceCode\":\""+reference+"\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
    void webhook(byte[] body) {
        long now=Instant.now().getEpochSecond();
        bank.receiveWebhook(body,"sha256="+SepayIntentService.sign("synthetic-test-webhook-secret",now,body),Long.toString(now));
    }
    BankTransfer onlyTransfer() { assertThat(transfers.count()).isOne();return transfers.findAll().get(0); }

    @Test void transferPaysTheOrderOnceHoweverOftenItIsSent() {
        assertThat(execute("INITIATE","SEPAY").get("status")).isEqualTo("WAITING_PAYMENT");
        assertThat(code()).matches("EATZY[2-9A-HJ-NP-Z]{10}");
        var body=transfer(1,110,"MBVCB.123 "+code()+" chuyen tien","FT1");
        webhook(body);webhook(body);
        assertThat(participant.status(10L).get("status")).isEqualTo("PAID");
        assertThat(balance(99)).isEqualByComparingTo("2110");assertThat(ledger.count()).isOne();
        assertThat(onlyTransfer().getStatus()).isEqualTo(BankTransfer.Status.MATCHED);
    }
    @Test void reconciliationKnowsTheTransferOfTheWebhookByItsBankReference() throws Exception {
        execute("INITIATE","SEPAY");webhook(transfer(1,110,code(),"FT2"));
        var row=new ObjectMapper().readTree("{\"id\":\"a1b2c3d4-e5f6-7890-abcd-ef1234567890\",\"transaction_date\":\"2026-12-30 10:00:00\",\"account_number\":\"0000000001\","
                +"\"va\":null,\"transfer_type\":\"in\",\"amount_in\":110,\"amount_out\":0,\"transaction_content\":\""+code()+"\",\"reference_number\":\"FT2\",\"code\":null}");
        assertThat(bank.receive(SepayTransfer.fromApi(row))).isFalse();
        assertThat(ledger.count()).isOne();
    }
    @Test void reconciliationPaysAnOrderWhoseWebhookWasLost() throws Exception {
        execute("INITIATE","SEPAY");
        var row=new ObjectMapper().readTree("{\"id\":\"uuid\",\"transaction_date\":\"2026-12-30 10:00:00\",\"account_number\":\"0000000001\",\"transfer_type\":\"in\","
                +"\"amount_in\":110,\"transaction_content\":\"x "+code()+"\",\"reference_number\":\"FT3\"}");
        assertThat(bank.receive(SepayTransfer.fromApi(row))).isTrue();
        assertThat(participant.status(10L).get("status")).isEqualTo("PAID");
    }
    @Test void transferAfterTheOrderWasCancelledGoesToTheWalletOfTheCustomer() {
        execute("INITIATE","SEPAY");execute("CANCEL","SEPAY");webhook(transfer(1,110,code(),"FT4"));
        assertThat(balance(1)).isEqualByComparingTo("1110");assertThat(balance(99)).isEqualByComparingTo("2000");
        assertThat(participant.status(10L).get("status")).isEqualTo("REFUNDED");
        assertThat(onlyTransfer().getStatus()).isEqualTo(BankTransfer.Status.REFUNDED);
    }
    @Test void wrongAmountPaysNothingAndCanBeReturnedToTheCustomerOnce() {
        execute("INITIATE","SEPAY");webhook(transfer(1,100,code(),"FT5"));
        assertThat(participant.status(10L).get("status")).isEqualTo("WAITING_PAYMENT");assertThat(ledger.count()).isZero();
        assertThat(bank.describe(10L,1L).needsReview()).isTrue();
        long id=onlyTransfer().getId();bank.resolve(id,true,"returned");
        assertThat(balance(1)).isEqualByComparingTo("1100");assertThat(balance(99)).isEqualByComparingTo("2000");
        assertThatThrownBy(()->bank.resolve(id,true,null)).hasMessageContaining("409");
        assertThat(balance(1)).isEqualByComparingTo("1100");
    }
    @Test void secondTransferForAPaidOrderIsKeptForAnAdmin() {
        execute("INITIATE","SEPAY");webhook(transfer(1,110,code(),"FT6"));webhook(transfer(2,110,code(),"FT7"));
        assertThat(balance(99)).isEqualByComparingTo("2110");
        assertThat(transfers.findAll()).extracting(BankTransfer::getStatus)
                .containsExactlyInAnyOrder(BankTransfer.Status.MATCHED,BankTransfer.Status.NEEDS_REVIEW);
    }
    @Test void transferWithoutACodeIsStoredButPaysNothing() {
        execute("INITIATE","SEPAY");webhook(transfer(1,110,"tien an trua","FT8"));
        assertThat(onlyTransfer().getStatus()).isEqualTo(BankTransfer.Status.UNMATCHED);
        assertThat(participant.status(10L).get("status")).isEqualTo("WAITING_PAYMENT");
    }
    @Test void forgedOldOrChangedWebhooksAreRejected() {
        execute("INITIATE","SEPAY");var body=transfer(1,110,code(),"FT9");long now=Instant.now().getEpochSecond();
        var signature="sha256="+SepayIntentService.sign("synthetic-test-webhook-secret",now,body);
        assertThatThrownBy(()->bank.receiveWebhook(body,"sha256="+"0".repeat(64),Long.toString(now))).hasMessageContaining("401");
        assertThatThrownBy(()->bank.receiveWebhook(body,null,null)).hasMessageContaining("401");
        assertThatThrownBy(()->bank.receiveWebhook(transfer(1,110,code(),"FT0"),signature,Long.toString(now))).hasMessageContaining("401");
        assertThatThrownBy(()->bank.receiveWebhook(body,"sha256="+SepayIntentService.sign("synthetic-test-webhook-secret",now-600,body),Long.toString(now-600))).hasMessageContaining("401");
        assertThat(transfers.count()).isZero();
    }
    @Test void paymentPageIsOnlyForTheCustomerOfTheOrder() {
        execute("INITIATE","SEPAY");var page=bank.describe(10L,1L);
        assertThat(page.transfer().content()).isEqualTo(code());assertThat(page.transfer().qrUrl()).contains("acc=0000000001").contains("amount=110").contains("des="+code());
        assertThatThrownBy(()->bank.describe(10L,2L)).hasMessageContaining("404");
        webhook(transfer(1,110,code(),"FT10"));assertThat(bank.describe(10L,1L).transfer()).isNull();
    }
    @Test void sameTransferAtTheSameMomentIsBookedOnce() throws Exception {
        execute("INITIATE","SEPAY");var body=transfer(1,110,code(),"FT11");
        var pool=Executors.newFixedThreadPool(4);var go=new CountDownLatch(1);
        try {
            List<Future<?>> all=new ArrayList<>();
            for(int i=0;i<4;i++) all.add(pool.submit(()->{go.await();webhook(body);return null;}));
            go.countDown();for(var one:all) one.get(20,TimeUnit.SECONDS);
        } finally {pool.shutdownNow();}
        assertThat(balance(99)).isEqualByComparingTo("2110");assertThat(transfers.count()).isOne();
    }

    // ---- top-ups of a wallet
    com.eatzy.payment.dto.response.ResTopUpDTO topUp(long user,long amount) { return topUps.start(user,BigDecimal.valueOf(amount)); }

    @Test void topUpGoesToTheWalletOnceHoweverOftenTheTransferIsSent() {
        var asked=topUp(7,50_000);
        assertThat(asked.status()).isEqualTo("WAITING_PAYMENT");assertThat(asked.transfer().qrUrl()).contains("amount=50000");
        var body=transfer(1,50_000,"MBVCB.9 "+asked.transfer().content()+" nap vi","TU1");webhook(body);webhook(body);
        assertThat(balance(7)).isEqualByComparingTo("51000");assertThat(balance(99)).isEqualByComparingTo("2000");
        var entry=ledger.findAll().get(0);assertThat(ledger.count()).isOne();
        assertThat(entry.getTransactionType()).isEqualTo(com.eatzy.payment.domain.enums.TransactionType.DEPOSIT);
        assertThat(entry.getOrderId()).isNull();assertThat(entry.getBalanceAfter()).isEqualByComparingTo("51000");
        assertThat(onlyTransfer().getStatus()).isEqualTo(BankTransfer.Status.MATCHED);
        var paid=topUps.get(asked.id(),7L);assertThat(paid.status()).isEqualTo("PAID");assertThat(paid.transfer()).isNull();
    }
    @Test void topUpMakesTheWalletOfSomebodyWhoHasNone() {
        webhook(transfer(1,20_000,topUp(55,20_000).transfer().content(),"TU2"));assertThat(balance(55)).isEqualByComparingTo("20000");
    }
    @Test void topUpThatIsPaidLateStillGoesToTheWallet() {
        var asked=topUp(7,50_000);var row=topUpRows.findById(asked.id()).orElseThrow();row.setExpiresAt(Instant.now().minusSeconds(1));topUpRows.saveAndFlush(row);
        assertThat(topUps.get(asked.id(),7L).status()).isEqualTo("EXPIRED");assertThat(topUps.get(asked.id(),7L).transfer()).isNull();
        webhook(transfer(1,50_000,asked.transfer().content(),"TU3"));
        assertThat(balance(7)).isEqualByComparingTo("51000");assertThat(topUps.get(asked.id(),7L).status()).isEqualTo("PAID");
    }
    @Test void topUpOfAnotherAmountWaitsForAnAdminWhoCanPutItIntoTheWalletOnce() {
        var asked=topUp(7,50_000);webhook(transfer(1,40_000,asked.transfer().content(),"TU4"));
        assertThat(balance(7)).isEqualByComparingTo("1000");assertThat(topUps.get(asked.id(),7L).needsReview()).isTrue();
        var row=onlyTransfer();assertThat(row.getStatus()).isEqualTo(BankTransfer.Status.NEEDS_REVIEW);
        bank.resolve(row.getId(),true,null);assertThat(balance(7)).isEqualByComparingTo("41000");
        assertThat(topUps.get(asked.id(),7L).status()).isEqualTo("PAID");assertThat(topUps.get(asked.id(),7L).amount()).isEqualByComparingTo("40000");
        assertThatThrownBy(()->bank.resolve(row.getId(),true,null)).hasMessageContaining("409");assertThat(balance(7)).isEqualByComparingTo("41000");
    }
    @Test void secondTransferForTheSameTopUpIsKeptForAnAdmin() {
        var content=topUp(7,50_000).transfer().content();webhook(transfer(1,50_000,content,"TU5"));webhook(transfer(2,50_000,content,"TU6"));
        assertThat(balance(7)).isEqualByComparingTo("51000");
        assertThat(transfers.findAll()).extracting(BankTransfer::getStatus).containsExactlyInAnyOrder(BankTransfer.Status.MATCHED,BankTransfer.Status.NEEDS_REVIEW);
    }
    @Test void sameTopUpIsShownAgainAndOnlyToItsOwner() {
        var first=topUp(7,50_000);
        assertThat(topUp(7,50_000).id()).isEqualTo(first.id());assertThat(topUp(7,60_000).id()).isNotEqualTo(first.id());
        assertThat(topUp(1,50_000).id()).isNotEqualTo(first.id());
        assertThatThrownBy(()->topUps.get(first.id(),1L)).hasMessageContaining("404");
    }
    @Test void topUpsHaveLimits() {
        for(long amount:new long[]{-50_000,0,9_999,100_000_001}) assertThatThrownBy(()->topUp(7,amount)).hasMessageContaining("400");
        assertThatThrownBy(()->topUps.start(7L,null)).hasMessageContaining("400");
        assertThatThrownBy(()->topUps.start(7L,new BigDecimal("10000.5"))).hasMessageContaining("400");
        for(int i=0;i<10;i++) topUp(7,10_000+i);
        assertThatThrownBy(()->topUp(7,20_000)).hasMessageContaining("429");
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
        static SepayIntentService sepay() {
            var c=new com.eatzy.payment.config.SepayConfiguration();c.setAccountNumber("0000000001");c.setAccountName("EATZY TEST");
            c.setBankCode("MB");c.setWebhookSecret("synthetic-test-webhook-secret");return new SepayIntentService(c);
        }
        @Bean SepayIntentService sepayIntent(){return sepay();}
        @Bean WalletTopUpService walletTopUps(WalletTopUpRepository topUps,BankTransferRepository transfers,SepayIntentService intents) {
            return new WalletTopUpService(topUps,transfers,intents);
        }
        @Bean BankTransferService bankTransfers(BankTransferRepository transfers,OrderPaymentRepository payments,WalletTopUpRepository topUps,
                PaymentParticipantService participant,SepayIntentService intents,PlatformTransactionManager manager) {
            return new BankTransferService(transfers,payments,topUps,participant,intents,new ObjectMapper().findAndRegisterModules(),manager);
        }
        @Bean PaymentParticipantService participant(PaymentOperationRepository ops,OrderPaymentRepository payments,
                WalletRepository wallets,WalletTransactionRepository ledger,VoucherRepository vouchers,VoucherReservationRepository reservations,
                VNPayIntentService provider,PlatformTransactionManager manager,EntityManagerFactory emf) {
            return new PaymentParticipantService(ops,payments,wallets,ledger,vouchers,reservations,provider,sepay(),
                    new ObjectMapper().findAndRegisterModules(),manager,SharedEntityManagerCreator.createSharedEntityManager(emf),"99");
        }
    }
}
