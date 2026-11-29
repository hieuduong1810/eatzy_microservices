package com.eatzy.payment.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.payment.designpattern.adapter.AuthServiceClient;
import com.eatzy.payment.designpattern.adapter.OrderServiceClient;
import com.eatzy.payment.designpattern.adapter.SystemConfigServiceClient;
import com.eatzy.payment.designpattern.strategy.PaymentStrategyFactory;
import com.eatzy.payment.designpattern.strategy.WalletStrategy;
import com.eatzy.payment.domain.Wallet;
import com.eatzy.payment.domain.Voucher;
import com.eatzy.payment.domain.WalletTransaction;
import com.eatzy.payment.domain.enums.TransactionType;
import com.eatzy.payment.dto.request.ReqPaymentInitiateDTO;
import com.eatzy.payment.repository.WalletRepository;
import com.eatzy.payment.repository.WalletTransactionRepository;
import com.eatzy.payment.repository.VoucherRepository;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/** Tests use committed, independent transactions; a test transaction must not hide rollback bugs. */
@SpringJUnitConfig(WalletTransactionIntegrationTest.TestConfiguration.class)
class WalletTransactionIntegrationTest {
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired WalletRepository wallets;
    @Autowired WalletTransactionRepository transactions;
    @Autowired WalletTransactionService service;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired PaymentService payments;
    @Autowired WalletStrategy walletStrategy;
    @Autowired AuthServiceClient authService;
    @Autowired VoucherService vouchers;
    @Autowired VoucherRepository voucherRepository;

    private Wallet wallet;

    @BeforeEach
    void setUp() {
        reset(authService);
        transactions.deleteAll();
        wallets.deleteAll();
        voucherRepository.deleteAll();
        wallet = wallets.saveAndFlush(Wallet.builder().userId(1L).balance(new BigDecimal("100.00")).build());
    }

    @Test
    void insufficientBalanceDoesNotLeaveSuccessLedger() {
        WalletTransaction debit = WalletTransaction.builder().wallet(wallet).amount(new BigDecimal("-150.00"))
                .transactionType(TransactionType.PAYMENT).status("SUCCESS").build();

        assertThatThrownBy(() -> service.createWalletTransaction(debit))
                .isInstanceOf(IdInvalidException.class).hasMessage("Insufficient balance");

        assertThat(transactions.count()).isZero();
        assertBalance("100.00");
    }

    @Test
    void byUserWithdrawalRollsBackLedgerWhenBalanceIsInsufficient() {
        assertThatThrownBy(() -> service.withdrawFromWalletByUserId(1L, new BigDecimal("150.00"),
                "withdraw", 9L, TransactionType.PAYMENT)).isInstanceOf(IdInvalidException.class);

        assertThat(transactions.count()).isZero();
        assertBalance("100.00");
    }

    @Test
    void checkedWithdrawalFailureRollsBackAutoCreatedWallet() {
        assertThatThrownBy(() -> service.withdrawFromWalletByUserId(2L, new BigDecimal("10.00"),
                "must roll back new wallet", 9L, TransactionType.PAYMENT)).isInstanceOf(IdInvalidException.class);

        assertThat(wallets.findByUserId(2L)).isEmpty();
        assertThat(transactions.count()).isZero();
        assertBalance("100.00");
    }

    @Test
    void invalidByUserAmountDoesNotCreateWalletOrLedger() {
        for (BigDecimal amount : new BigDecimal[]{null, BigDecimal.ZERO, BigDecimal.ONE.negate()}) {
            assertThatThrownBy(() -> service.depositToWalletByUserId(2L, amount, "invalid", null, null))
                    .isInstanceOf(IdInvalidException.class);
            assertThatThrownBy(() -> service.withdrawFromWalletByUserId(2L, amount, "invalid", null, null))
                    .isInstanceOf(IdInvalidException.class);
        }
        assertThat(wallets.findByUserId(2L)).isEmpty();
        assertThat(transactions.count()).isZero();
    }

    @Test
    void balanceAfterComesFromActualCommittedBalance() throws Exception {
        var result = service.depositToWallet(wallet.getId(), new BigDecimal("25.00"), "deposit", null);
        assertThat(result.getBalanceAfter()).isEqualByComparingTo("125.00");
        assertThat(transactions.findById(result.getId()).orElseThrow().getBalanceAfter())
                .isEqualByComparingTo("125.00");
        assertBalance("125.00");
    }

    @Test
    void walletPaymentCannotSucceedWithoutReceivingAdminWallet() {
        var request = new ReqPaymentInitiateDTO();
        request.setCustomerId(1L);
        request.setOrderId(9L);
        request.setAmount(new BigDecimal("20.00"));
        when(authService.getUserByEmail("admin@gmail.com")).thenReturn(Map.of("id", 2));

        assertThatThrownBy(() -> walletStrategy.initiatePayment(request))
                .isInstanceOf(IdInvalidException.class).hasMessage("Admin wallet not found");

        assertBalance("100.00");
        assertThat(transactions.count()).isZero();
    }

    @Test
    void walletPaymentTransfersBetweenTwoWalletsWithBalancedLedger() throws Exception {
        Wallet admin = prepareAdmin("10.00");
        var request = walletPaymentRequest("20.00");

        assertThat(walletStrategy.initiatePayment(request)).containsEntry("success", true)
                .containsEntry("status", "PAID");

        assertBalance("80.00");
        assertThat(wallets.findById(admin.getId()).orElseThrow().getBalance()).isEqualByComparingTo("30.00");
        assertBalancedLedger(TransactionType.PAYMENT_RECEIVED, "80.00", "30.00");
    }

    @Test
    void codPaymentTransfersBetweenTwoWalletsWithBalancedLedger() throws Exception {
        Wallet admin = prepareAdmin("10.00");

        assertThat(payments.processCODPaymentOnDelivery(9L, 1L, new BigDecimal("30.00")))
                .containsEntry("success", true);

        assertBalance("70.00");
        assertThat(wallets.findById(admin.getId()).orElseThrow().getBalance()).isEqualByComparingTo("40.00");
        assertBalancedLedger(TransactionType.COD_RECEIVED, "70.00", "40.00");
    }

    @Test
    void receivingWalletFailureRollsBackFirstDebitAndItsLedger() {
        // DECIMAL(15,2) is full. The recipient UPDATE fails after the sender debit+ledger succeeded.
        Wallet admin = prepareAdmin("9999999999999.99");

        assertThatThrownBy(() -> walletStrategy.initiatePayment(walletPaymentRequest("20.00")))
                .isInstanceOf(DataAccessException.class).hasRootCauseInstanceOf(java.sql.SQLException.class);

        assertBalance("100.00");
        assertThat(wallets.findById(admin.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("9999999999999.99");
        assertThat(transactions.count()).isZero();
    }

    private Wallet prepareAdmin(String balance) {
        Wallet admin = wallets.saveAndFlush(Wallet.builder().userId(2L).balance(new BigDecimal(balance)).build());
        when(authService.getUserByEmail("admin@gmail.com")).thenReturn(Map.of("id", 2));
        return admin;
    }

    private ReqPaymentInitiateDTO walletPaymentRequest(String amount) {
        var request = new ReqPaymentInitiateDTO();
        request.setCustomerId(1L);
        request.setOrderId(9L);
        request.setAmount(new BigDecimal(amount));
        return request;
    }

    private void assertBalancedLedger(TransactionType receivedType, String debitBalance, String creditBalance) {
        var ledger = transactions.findByOrderId(9L);
        assertThat(ledger).hasSize(2);
        assertThat(ledger).extracting(WalletTransaction::getStatus).containsOnly("SUCCESS");
        assertThat(ledger).extracting(WalletTransaction::getTransactionType)
                .containsExactlyInAnyOrder(TransactionType.PAYMENT, receivedType);
        assertThat(ledger.stream().map(WalletTransaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(ledger.stream().filter(tx -> tx.getAmount().signum() < 0).findFirst().orElseThrow().getBalanceAfter())
                .isEqualByComparingTo(debitBalance);
        assertThat(ledger.stream().filter(tx -> tx.getAmount().signum() > 0).findFirst().orElseThrow().getBalanceAfter())
                .isEqualByComparingTo(creditBalance);
    }

    @Test
    void codPaymentCannotDebitDriverWhenAdminCannotBeResolved() {
        assertThatThrownBy(() -> payments.processCODPaymentOnDelivery(9L, 1L, new BigDecimal("20.00")))
                .isInstanceOf(IdInvalidException.class).hasMessage("Admin user not found");

        assertBalance("100.00");
        assertThat(transactions.count()).isZero();
    }

    @Test
    void negativeRefundCannotReverseTheMoneyFlow() {
        assertThatThrownBy(() -> payments.processRefund(9L, 1L, new BigDecimal("-20.00")))
                .isInstanceOf(IdInvalidException.class);
        assertThat(transactions.count()).isZero();
        assertBalance("100.00");
    }

    @Test
    void rejectedVoucherQuantityChangeDoesNotPersistEarlierFieldChanges() {
        Voucher original = new Voucher();
        original.setCode("AUDIT");
        original.setDescription("original");
        original.setTotalQuantity(10);
        original.setRemainingQuantity(1);
        original = voucherRepository.saveAndFlush(original);
        Voucher update = new Voucher();
        update.setId(original.getId());
        update.setDescription("must roll back");
        update.setTotalQuantity(-2);

        assertThatThrownBy(() -> vouchers.updateVoucher(update)).isInstanceOf(IdInvalidException.class);
        Voucher persisted = voucherRepository.findById(original.getId()).orElseThrow();
        assertThat(persisted.getDescription()).isEqualTo("original");
        assertThat(persisted.getTotalQuantity()).isEqualTo(10);
        assertThat(persisted.getRemainingQuantity()).isEqualTo(1);
    }

    @Test
    void concurrentDebitsFromSameSnapshotCannotOverspendOrLeaveSuccessLedger() throws Exception {
        List<Boolean> results = runConcurrent(2, () -> {
            // Force both transactions to load the same balance before either submits a debit.
            return service.withdrawFromWalletByUserId(1L, new BigDecimal("80.00"), "concurrent", 10L,
                    TransactionType.PAYMENT) != null;
        }, true);

        assertThat(results).containsExactlyInAnyOrder(true, false);
        assertBalance("20.00");
        assertThat(transactions.count()).isEqualTo(1);
    }

    @Test
    void concurrentCreditsFromSameSnapshotDoNotLoseUpdates() throws Exception {
        List<Boolean> results = runConcurrent(6, () -> service.depositToWalletByUserId(1L,
                new BigDecimal("10.00"), "concurrent", null, TransactionType.DEPOSIT) != null, false);

        assertThat(results).containsOnly(true).hasSize(6);
        assertBalance("160.00");
        assertThat(transactions.count()).isEqualTo(6);
        assertThat(transactions.findAll()).extracting(WalletTransaction::getBalanceAfter)
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactlyInAnyOrder(new BigDecimal("110.00"), new BigDecimal("120.00"),
                        new BigDecimal("130.00"), new BigDecimal("140.00"), new BigDecimal("150.00"),
                        new BigDecimal("160.00"));
    }

    private List<Boolean> runConcurrent(int count, CheckedOperation operation, boolean expectInsufficient)
            throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(count);
        CountDownLatch snapshotsLoaded = new CountDownLatch(count);
        CountDownLatch execute = new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(executor.submit(() -> {
                    try {
                        return new TransactionTemplate(transactionManager).execute(status -> {
                            assertThat(wallets.findById(wallet.getId()).orElseThrow().getBalance())
                                    .isEqualByComparingTo("100.00");
                            snapshotsLoaded.countDown();
                            try {
                                assertThat(execute.await(10, TimeUnit.SECONDS)).isTrue();
                                return operation.run();
                            } catch (IdInvalidException error) {
                                status.setRollbackOnly();
                                if (expectInsufficient && "Insufficient balance".equals(error.getMessage())) {
                                    return false;
                                }
                                throw new IllegalStateException(error);
                            } catch (Exception error) {
                                throw new IllegalStateException(error);
                            }
                        });
                    } catch (Exception error) {
                        throw new IllegalStateException(error);
                    }
                }));
            }
            assertThat(snapshotsLoaded.await(10, TimeUnit.SECONDS)).isTrue();
            execute.countDown();
            List<Boolean> results = new ArrayList<>();
            for (Future<Boolean> future : futures) {
                results.add(future.get(20, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            execute.countDown();
            executor.shutdownNow();
        }
    }

    private void assertBalance(String expected) {
        assertThat(wallets.findById(wallet.getId()).orElseThrow().getBalance()).isEqualByComparingTo(expected);
    }

    @Test void historyPageUsesTwoSqlStatementsNoEntitiesAndOneBoundedAuthBatch() {
        var other = wallets.saveAndFlush(Wallet.builder().userId(2L).balance(BigDecimal.TEN).build());
        for (int i = 0; i < 25; i++) transactions.saveAndFlush(WalletTransaction.builder()
                .wallet(i % 2 == 0 ? wallet : other).amount(BigDecimal.ONE).balanceAfter(BigDecimal.TEN)
                .transactionType(TransactionType.DEPOSIT).status("SUCCESS").description("Synthetic " + i)
                .createdAt(java.time.Instant.parse("2026-01-01T00:00:00Z")).build());
        when(authService.getUserDisplays(org.mockito.ArgumentMatchers.anyList())).thenReturn(List.of(
                new com.eatzy.common.dto.UserDisplay(1L, "First"), new com.eatzy.common.dto.UserDisplay(2L, "Second")));
        var stats = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true); stats.clear();
        try {
            var page = service.getWalletTransactionsByWalletIdWithSpec(null, null,
                    org.springframework.data.domain.PageRequest.of(0, 20));
            assertThat(page.getMeta().getTotal()).isEqualTo(25);
            var rows = (List<com.eatzy.payment.dto.response.ResWalletTransactionDTO>) page.getResult();
            assertThat(rows).hasSize(20);
            assertThat(rows).extracting(r -> r.getWallet().getUser().getName()).contains("First", "Second");
            assertThat(rows).extracting(com.eatzy.payment.dto.response.ResWalletTransactionDTO::getId)
                    .isSortedAccordingTo(java.util.Comparator.reverseOrder());
            assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(2);
            assertThat(stats.getEntityLoadCount()).isZero();
            org.mockito.Mockito.verify(authService).getUserDisplays(org.mockito.ArgumentMatchers.argThat(
                    ids -> ids.size() == 2 && ids.containsAll(List.of(1L, 2L))));
            org.mockito.Mockito.verifyNoMoreInteractions(authService);
        } finally { stats.setStatisticsEnabled(false); }
    }

    @Test void authOutageStillReturnsLedgerWithStableUserId() {
        transactions.saveAndFlush(WalletTransaction.builder().wallet(wallet).amount(BigDecimal.ONE)
                .transactionType(TransactionType.DEPOSIT).status("SUCCESS").build());
        when(authService.getUserDisplays(List.of(1L))).thenThrow(new IllegalStateException("Synthetic outage"));
        var page = service.getWalletTransactionsByWalletIdWithSpec(wallet.getId(), null,
                org.springframework.data.domain.PageRequest.of(0, 20));
        var rows = (List<com.eatzy.payment.dto.response.ResWalletTransactionDTO>) page.getResult();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getWallet().getUser().getId()).isEqualTo(1L);
        assertThat(rows.get(0).getWallet().getUser().getName()).isNull();
    }

    @Test void historyCapsPageSizeAndRejectsUnboundedAssociationSorts() {
        var page = service.getWalletTransactionsByWalletIdWithSpec(null, null,
                org.springframework.data.domain.PageRequest.of(0, 1000));
        assertThat(page.getMeta().getPageSize()).isEqualTo(100);
        assertThatThrownBy(() -> service.getWalletTransactionsByWalletIdWithSpec(null, null,
                org.springframework.data.domain.PageRequest.of(0, 20, org.springframework.data.domain.Sort.by("wallet.balance"))))
                .isInstanceOf(IllegalArgumentException.class);
        org.mockito.Mockito.verifyNoInteractions(authService);
    }

    @Test void searchUsesPersistedColumnsAndRemainsInsideAnAdditionalScope() {
        transactions.saveAndFlush(WalletTransaction.builder().wallet(wallet).amount(BigDecimal.ONE)
                .transactionType(TransactionType.DEPOSIT).description("O'Reilly 100%_ synthetic").status("SUCCESS").build());
        transactions.saveAndFlush(WalletTransaction.builder().wallet(wallet).amount(BigDecimal.ONE)
                .transactionType(TransactionType.PAYMENT).description("OReilly 100ab synthetic").status("SUCCESS").build());
        var page = org.springframework.data.domain.PageRequest.of(0, 20);
        assertThat(service.searchTransactions(null, page, "100%_").getMeta().getTotal()).isEqualTo(1);
        assertThat(service.searchTransactions(null, page, "O'Reilly").getMeta().getTotal()).isEqualTo(1);
        assertThat(service.searchTransactions(null, page, "deposit").getMeta().getTotal()).isEqualTo(1);
        assertThat(service.searchTransactions((root, query, cb) -> cb.equal(root.get("wallet").get("id"), -1),
                page, "deposit").getMeta().getTotal()).isZero();
    }

    @Test void myHistoryAppliesTheFilterAndSearchWithoutEscapingItsJwtWallet() throws Exception {
        var other = wallets.saveAndFlush(Wallet.builder().userId(2L).balance(BigDecimal.TEN).build());
        transactions.saveAndFlush(WalletTransaction.builder().wallet(wallet).amount(BigDecimal.ONE)
                .transactionType(TransactionType.DEPOSIT).description("Own deposit").status("SUCCESS").build());
        transactions.saveAndFlush(WalletTransaction.builder().wallet(wallet).amount(BigDecimal.ONE.negate())
                .transactionType(TransactionType.PAYMENT).description("Own payment").status("SUCCESS").build());
        var foreign = transactions.saveAndFlush(WalletTransaction.builder().wallet(other).amount(BigDecimal.ONE)
                .transactionType(TransactionType.DEPOSIT).description("Foreign deposit").status("SUCCESS").build());
        var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("synthetic")
                .header("alg", "none").claim("user", Map.of("id", 1L)).build();
        var context = org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt));
        org.springframework.security.core.context.SecurityContextHolder.setContext(context);
        try {
            var page = org.springframework.data.domain.PageRequest.of(0, 20);
            assertThat(service.getMyTransactions((root, query, cb) -> cb.equal(root.get("transactionType"), TransactionType.DEPOSIT),
                    page, null, null).getMeta().getTotal()).isEqualTo(1);
            assertThat(service.getMyTransactions(null, page, "deposit", foreign.getId()).getMeta().getTotal()).isEqualTo(1);
            assertThat(service.getMyTransactions(null, page, "no match", foreign.getId()).getMeta().getTotal()).isZero();
            assertThat(service.getMyTransactions((root, query, cb) -> cb.equal(root.get("wallet").get("id"), other.getId()),
                    page, "deposit", null).getMeta().getTotal()).isZero();
        } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
    }

    @FunctionalInterface
    interface CheckedOperation {
        boolean run() throws Exception;
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableJpaRepositories(basePackageClasses = WalletRepository.class)
    @Import({WalletService.class, WalletProvisioner.class, WalletTransactionService.class, PaymentService.class, WalletStrategy.class})
    static class TestConfiguration {
        @Bean
        DataSource dataSource() {
            if ("true".equalsIgnoreCase(System.getenv("EATZY_AUDIT_MARIADB"))) {
                return new DriverManagerDataSource("jdbc:mariadb://127.0.0.1:13317/eatzy_audit",
                        "audit", "audit-local-only");
            }
            return new DriverManagerDataSource(
                    "jdbc:h2:mem:wallet-audit;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000", "sa", "");
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(dataSource);
            factory.setPackagesToScan(Wallet.class.getPackageName());
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
            return factory;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
            return new JpaTransactionManager(entityManagerFactory);
        }

        @Bean AuthServiceClient authServiceClient() { return mock(AuthServiceClient.class); }
        @Bean OrderServiceClient orderServiceClient() { return mock(OrderServiceClient.class); }
        @Bean VoucherService voucherService(VoucherRepository repository, OrderServiceClient orders,
                                           AuthServiceClient auth) {
            return new VoucherService(repository, orders, auth, mock(com.eatzy.payment.repository.VoucherReservationRepository.class));
        }
        @Bean PaymentStrategyFactory paymentStrategyFactory() { return mock(PaymentStrategyFactory.class); }
        @Bean SystemConfigServiceClient systemConfigServiceClient() { return mock(SystemConfigServiceClient.class); }
    }
}
