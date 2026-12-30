package com.eatzy.payment.service;

import com.eatzy.payment.config.SecurityConfiguration;
import com.eatzy.payment.controller.VoucherController;
import com.eatzy.payment.domain.Voucher;
import com.eatzy.payment.repository.*;
import com.eatzy.common.exception.GlobalException;
import com.eatzy.common.config.FormatRestResponse;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual filter/method rules, expression parser and DB writes; crypto/account/display fixtures are synthetic. */
@SpringJUnitWebConfig({SecurityConfiguration.class, PaymentParticipantIntegrationTest.Config.class,
        VoucherAdministrationIntegrationTest.Config.class, VoucherCheckoutIntegrationTest.Config.class, VoucherAuthorizationHttpTest.Web.class})
@TestPropertySource(properties = "EATZY_ORDER_SERVICE_TOKEN=synthetic-voucher-service-token-12345678901234567890")
class VoucherAuthorizationHttpTest {
    static final com.sun.net.httpserver.HttpServer accounts = accountFixture();
    static com.sun.net.httpserver.HttpServer accountFixture() {
        try {
            var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/v1/auth/account", exchange -> {
                String role = Objects.toString(exchange.getRequestHeaders().getFirst("Authorization"), "").replace("Bearer ", "");
                if (!List.of("ADMIN", "CUSTOMER", "DRIVER", "RESTAURANT").contains(role)) {
                    exchange.sendResponseHeaders(401, -1); exchange.close(); return;
                }
                byte[] body = ("{\"data\":{\"user\":{\"id\":9,\"adminAreas\":" + (role.equals("ADMIN") ? "[\"FINANCE\",\"PROMOTIONS\"]" : "null")
                        + ",\"role\":{\"name\":\"" + role + "\",\"active\":true}}}}")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body); exchange.close();
            });
            server.start(); return server;
        } catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
    }
    @org.springframework.test.context.DynamicPropertySource
    static void endpoints(org.springframework.test.context.DynamicPropertyRegistry properties) {
        properties.add("app.jwks.uri", () -> "http://127.0.0.1:" + accounts.getAddress().getPort() + "/.well-known/jwks.json");
    }
    @AfterAll static void stopFixture() { accounts.stop(0); }
    @Configuration @EnableWebMvc @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
    @ComponentScan("com.turkraft.springfilter")
    @Import({VoucherController.class, com.eatzy.payment.controller.PaymentController.class,
            com.eatzy.payment.controller.WalletController.class, com.eatzy.payment.controller.WalletTransactionController.class,
            WalletService.class, WalletProvisioner.class, WalletTransactionService.class, com.eatzy.payment.config.PaymentAccess.class,
            GlobalException.class, FormatRestResponse.class})
    static class Web implements org.springframework.web.servlet.config.annotation.WebMvcConfigurer {
        @Bean com.eatzy.payment.designpattern.adapter.AuthServiceClient displayAuth() { return org.mockito.Mockito.mock(com.eatzy.payment.designpattern.adapter.AuthServiceClient.class); }
        @Bean com.eatzy.payment.designpattern.adapter.OrderServiceClient displayOrders() { return org.mockito.Mockito.mock(com.eatzy.payment.designpattern.adapter.OrderServiceClient.class); }
        @Override public void addArgumentResolvers(List<org.springframework.web.method.support.HandlerMethodArgumentResolver> resolvers) {
            var paging = new org.springframework.data.web.PageableHandlerMethodArgumentResolver();
            paging.setOneIndexedParameters(true);
            resolvers.add(paging);
        }
    }
    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy chain;
    @Autowired VoucherRepository vouchers;
    @Autowired VoucherReservationRepository reservations;
    @Autowired WalletRepository wallets;
    @Autowired WalletTransactionRepository ledger;
    @Autowired WalletTransactionService transactions;
    @MockitoBean JwtDecoder decoder;
    MockMvc mvc;
    long id;
    long ownWallet;
    long foreignWallet;
    final String valid = "{\"code\":\"NEW\",\"discountType\":\"FIXED\",\"discountValue\":5,\"totalQuantity\":5,\"restaurantIds\":[2]}";

    @BeforeEach void seed() {
        ledger.deleteAll(); wallets.deleteAll();
        ownWallet = wallets.saveAndFlush(com.eatzy.payment.domain.Wallet.builder().userId(9L).balance(new BigDecimal("100")).build()).getId();
        foreignWallet = wallets.saveAndFlush(com.eatzy.payment.domain.Wallet.builder().userId(33L).balance(new BigDecimal("200")).build()).getId();
        for (long wallet : List.of(ownWallet, foreignWallet)) ledger.saveAndFlush(com.eatzy.payment.domain.WalletTransaction.builder()
                .wallet(wallets.findById(wallet).orElseThrow()).amount(BigDecimal.TEN).balanceAfter(new BigDecimal("100"))
                .transactionType(com.eatzy.payment.domain.enums.TransactionType.DEPOSIT).status("SUCCESS").createdAt(java.time.Instant.now()).build());
        reservations.deleteAll(); vouchers.deleteAll();
        id = vouchers.saveAndFlush(Voucher.builder().code("SEED").discountType("FIXED").discountValue(new BigDecimal("5"))
                .totalQuantity(5).remainingQuantity(3).active(false).restaurantIds(new ArrayList<>(List.of(2L))).build()).getId();
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(chain, new com.eatzy.payment.web.PaymentBodyLimitFilter()).build();
        for (var role : List.of("ADMIN", "CUSTOMER", "DRIVER", "RESTAURANT", "INTERNAL_ORDER")) {
            when(decoder.decode(role)).thenReturn(Jwt.withTokenValue(role).header("alg", "RS256")
                    .subject(role.toLowerCase() + "@example.test").claim("permission", List.of("ROLE_" + role))
                    .claim("user", Map.of("id", 9L)).build());
        }
    }

    @ParameterizedTest @ValueSource(strings = {"anonymous", "CUSTOMER", "DRIVER", "RESTAURANT", "INTERNAL_ORDER"})
    void onlyAdminCanCreateUpdateOrDisableVouchers(String role) throws Exception {
        var headers = new org.springframework.http.HttpHeaders();
        if (role.equals("INTERNAL_ORDER")) {
            headers.set("X-Eatzy-Service", "eatzy-order-service");
            headers.set("X-Eatzy-Service-Token", "synthetic-voucher-service-token-12345678901234567890");
        } else if (!role.equals("anonymous")) headers.setBearerAuth(role);
        int expected = role.equals("anonymous") ? 401 : 403;
        for (String path : List.of("/api/v1/vouchers", "/api/v1/vouchers/all-restaurants"))
            mvc.perform(post(path).headers(headers).contentType("application/json").content(valid))
                    .andExpect(status().is(expected));
        mvc.perform(put("/api/v1/vouchers").headers(headers).contentType("application/json")
                .content("{\"id\":" + id + ",\"active\":true}")).andExpect(status().is(expected));
        mvc.perform(delete("/api/v1/vouchers/" + id).headers(headers)).andExpect(status().is(expected));
        assertThat(vouchers.count()).isOne();
        var unchanged = vouchers.findById(id).orElseThrow();
        assertThat(unchanged.getActive()).isFalse(); assertThat(unchanged.getRemainingQuantity()).isEqualTo(3);
    }

    @Test void adminRenamesAndChangesOnlyExplicitFields() throws Exception {
        mvc.perform(put("/api/v1/vouchers").header("Authorization", "Bearer ADMIN").contentType("application/json")
                .content("{\"id\":" + id + ",\"code\":\"RENAMED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.code").value("RENAMED"))
                .andExpect(jsonPath("$.data.active").value(false)).andExpect(jsonPath("$.data.totalQuantity").value(5));
        mvc.perform(put("/api/v1/vouchers").header("Authorization", "Bearer ADMIN").contentType("application/json")
                .content("{\"id\":" + id + ",\"active\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.remainingQuantity").value(3));
        mvc.perform(delete("/api/v1/vouchers/" + id).header("Authorization", "Bearer ADMIN"))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        assertThat(vouchers.existsById(id)).isTrue();
    }

    @Test void adminCreateProtectsCountersAndKeepsRestrictedScope() throws Exception {
        mvc.perform(post("/api/v1/vouchers").header("Authorization", "Bearer ADMIN").contentType("application/json")
                .content(valid.substring(0, valid.length() - 1) + ",\"version\":500,\"remainingQuantity\":999}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.remainingQuantity").value(5))
                .andExpect(jsonPath("$.data.restaurants[0].id").value(2));
    }

    @Test void legacyRestaurantReferencesRemainRestrictedAndConflictingFieldsFail() throws Exception {
        mvc.perform(post("/api/v1/vouchers").header("Authorization", "Bearer ADMIN").contentType("application/json")
                .content(valid.replace("\"restaurantIds\":[2]", "\"restaurants\":[{\"id\":2,\"name\":\"ignored\"}]")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.restaurants[0].id").value(2));
        mvc.perform(put("/api/v1/vouchers").header("Authorization", "Bearer ADMIN").contentType("application/json")
                .content("{\"id\":" + id + ",\"restaurantIds\":[2],\"restaurants\":[{\"id\":3}]}"))
                .andExpect(status().isBadRequest());
        assertThat(vouchers.findById(id).orElseThrow().getActive()).isFalse();
    }

    @Test void explicitAllRestaurantCreateIsGlobal() throws Exception {
        mvc.perform(post("/api/v1/vouchers/all-restaurants").header("Authorization", "Bearer ADMIN")
                .contentType("application/json").content(valid))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.restaurants").isEmpty());
    }

    @ParameterizedTest @ValueSource(strings = {"ADMIN", "CUSTOMER", "DRIVER", "RESTAURANT"})
    void authenticatedReadsKeepExistingContract(String role) throws Exception {
        for (String path : List.of("/api/v1/vouchers/" + id, "/api/v1/vouchers/code/SEED", "/api/v1/vouchers?size=10", "/api/v1/vouchers/restaurant/2"))
            mvc.perform(get(path).header("Authorization", "Bearer " + role)).andExpect(status().isOk());
    }
    @Test void publicQuoteValidatesScopeAndInputBeforeAnyFinancialWrite() throws Exception {
        var v = vouchers.findById(id).orElseThrow(); v.setActive(true); vouchers.saveAndFlush(v);
        String body = "{\"voucherIds\":[" + id + "],\"subtotal\":10,\"deliveryFee\":50,\"restaurantId\":2,\"customerId\":9}";
        mvc.perform(post("/api/v1/payment/calculate-discount").contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(5.0));
        mvc.perform(post("/api/v1/payment/calculate-discount").contentType("application/json")
                .content(body.replace("\"restaurantId\":2", "\"restaurantId\":3")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(0.0));
        mvc.perform(post("/api/v1/payment/calculate-discount").contentType("application/json")
                .content(body.replace("\"subtotal\":10", "\"subtotal\":-1"))).andExpect(status().isBadRequest());
        assertThat(reservations.count()).isZero();
        assertThat(vouchers.findById(id).orElseThrow().getRemainingQuantity()).isEqualTo(3);
    }
    @Test void oversizedKnownAndUnknownLengthBodiesAreRejectedBeforeBindingOrWriting() throws Exception {
        byte[] body = ("{\"description\":\"" + "x".repeat(64 * 1024) + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        mvc.perform(post("/api/v1/vouchers").header("Authorization", "Bearer ADMIN").contentType("application/json").content(body))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.statusCode").value(413));
        mvc.perform(servlet -> {
            var request = new org.springframework.mock.web.MockHttpServletRequest(servlet, "POST", "/api/v1/payment/calculate-discount") {
                @Override public int getContentLength() { return -1; }
                @Override public long getContentLengthLong() { return -1; }
            };
            request.setContentType("application/json"); request.setContent(body); return request;
        }).andExpect(status().isPayloadTooLarge());
        assertThat(vouchers.count()).isOne(); assertThat(reservations.count()).isZero();
    }
    @ParameterizedTest @ValueSource(strings = {"id", "totalQuantity", "usageLimitPerUser", "restaurantIds", "restaurants"})
    void fractionalIntegerFieldsAreRejectedRatherThanSilentlyTruncated(String field) throws Exception {
        String body = switch (field) {
            case "id" -> "{\"id\":" + id + ".5,\"active\":true}";
            case "totalQuantity" -> valid.replace("\"totalQuantity\":5", "\"totalQuantity\":5.5");
            case "usageLimitPerUser" -> valid.substring(0, valid.length() - 1) + ",\"usageLimitPerUser\":1.5}";
            case "restaurantIds" -> valid.replace("\"restaurantIds\":[2]", "\"restaurantIds\":[2.5]");
            default -> valid.replace("\"restaurantIds\":[2]", "\"restaurants\":[{\"id\":2.5}]");
        };
        mvc.perform((field.equals("id") ? put("/api/v1/vouchers") : post("/api/v1/vouchers"))
                .header("Authorization", "Bearer ADMIN").contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
        assertThat(vouchers.count()).isOne(); assertThat(vouchers.findById(id).orElseThrow().getActive()).isFalse();
    }
    @ParameterizedTest @ValueSource(strings = {"CUSTOMER", "DRIVER", "RESTAURANT"})
    void walletAndHistoryReadsAreBoundToCurrentUserDespiteForeignQueryParameters(String role) throws Exception {
        mvc.perform(get("/api/v1/wallets/my-wallet?userId=33&walletId=" + foreignWallet).header("Authorization", "Bearer " + role))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value(9)).andExpect(jsonPath("$.data.balance").value(100));
        mvc.perform(get("/api/v1/wallet-transactions/my-transactions").header("Authorization", "Bearer " + role))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.result.length()").value(1))
                .andExpect(jsonPath("$.data.result[0].wallet.user.id").value(9));
        mvc.perform(get("/api/v1/wallet-transactions/wallet/" + ownWallet).header("Authorization", "Bearer " + role))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.result.length()").value(1));
        mvc.perform(get("/api/v1/wallet-transactions/wallet/" + foreignWallet).header("Authorization", "Bearer " + role))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/wallet-transactions").header("Authorization", "Bearer " + role)).andExpect(status().isForbidden());
    }
    @Test void adminCanReadAllHistoriesWhileAnonymousCannotReadPrivateFinance() throws Exception {
        mvc.perform(get("/api/v1/wallet-transactions").header("Authorization", "Bearer ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.result.length()").value(2));
        mvc.perform(get("/api/v1/wallet-transactions/wallet/" + foreignWallet).header("Authorization", "Bearer ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.result[0].wallet.user.id").value(33));
        for (String path : List.of("/api/v1/wallets/my-wallet", "/api/v1/wallet-transactions/my-transactions", "/api/v1/wallet-transactions/wallet/" + ownWallet))
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }
    @Test void adminWalletLookupReadsExistingOwnerWithoutCreatingOrMovingMoney() throws Exception {
        mvc.perform(get("/api/v1/wallets/user/33").header("Authorization", "Bearer ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value(33))
                .andExpect(jsonPath("$.data.balance").value(200));
        mvc.perform(get("/api/v1/wallets/user/99999").header("Authorization", "Bearer ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").doesNotExist());
        mvc.perform(get("/api/v1/wallets/user/0").header("Authorization", "Bearer ADMIN"))
                .andExpect(status().isBadRequest());
        assertThat(wallets.count()).isEqualTo(2); assertThat(ledger.count()).isEqualTo(2);
    }
    @Test void adminHistorySearchTreatsQuotesAndWildcardsAsLiteralText() throws Exception {
        var row = ledger.findAll().get(0);
        row.setDescription("O'Reilly 100%_ synthetic"); ledger.saveAndFlush(row);
        mvc.perform(get("/api/v1/wallet-transactions").header("Authorization", "Bearer ADMIN")
                .param("search", "O'Reilly 100%_"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.meta.total").value(1))
                .andExpect(jsonPath("$.data.result[0].id").value(row.getId()));
        mvc.perform(get("/api/v1/wallet-transactions").header("Authorization", "Bearer ADMIN")
                .param("search", "z".repeat(101))).andExpect(status().isBadRequest());
    }
    @Test void myHistorySearchAndForeignTransactionIdNeverEscapeCurrentWallet() throws Exception {
        var foreign = ledger.findAll().stream().filter(row -> row.getWallet().getId().equals(foreignWallet)).findFirst().orElseThrow();
        mvc.perform(get("/api/v1/wallet-transactions/my-transactions").header("Authorization", "Bearer DRIVER")
                .param("transactionId", foreign.getId().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.meta.total").value(0));
        mvc.perform(get("/api/v1/wallet-transactions/my-transactions").header("Authorization", "Bearer CUSTOMER")
                .param("search", "z".repeat(101))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/wallet-transactions/my-transactions").header("Authorization", "Bearer RESTAURANT")
                .param("transactionId", "0")).andExpect(status().isBadRequest());
    }
    @Test void realFilterParserCannotEscapeWalletScopeAndMyRouteNoLongerIgnoresFilter() throws Exception {
        mvc.perform(get("/api/v1/wallet-transactions/my-transactions").header("Authorization", "Bearer CUSTOMER")
                .param("filter", "wallet.id:" + foreignWallet))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.meta.total").value(0));
        mvc.perform(get("/api/v1/wallet-transactions/my-transactions").header("Authorization", "Bearer DRIVER")
                .param("filter", "wallet.id:" + foreignWallet + " or status:'SUCCESS'").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.meta.page").value(1))
                .andExpect(jsonPath("$.data.result.length()").value(1))
                .andExpect(jsonPath("$.data.result[0].wallet.user.id").value(9));
        mvc.perform(get("/api/v1/wallet-transactions/wallet/" + ownWallet).header("Authorization", "Bearer RESTAURANT")
                .param("filter", "wallet.id:" + foreignWallet))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.meta.total").value(0));
        mvc.perform(get("/api/v1/wallet-transactions").header("Authorization", "Bearer ADMIN")
                .param("filter", "wallet.id:" + foreignWallet))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.meta.total").value(1))
                .andExpect(jsonPath("$.data.result[0].wallet.user.id").value(33));
    }
    @ParameterizedTest @ValueSource(strings = {"status:(", "amount>"})
    void malformedFilterIsAClientErrorWithSafeEnvelope(String filter) throws Exception {
        mvc.perform(get("/api/v1/wallet-transactions/my-transactions").header("Authorization", "Bearer CUSTOMER")
                .param("filter", filter))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.statusCode").value(400))
                .andExpect(jsonPath("$.message").value("Request fields, types or required headers are invalid"));
    }
    @ParameterizedTest @ValueSource(strings = {"anonymous", "CUSTOMER", "DRIVER", "RESTAURANT"})
    void nonAdminCannotEnumerateWalletsEvenWhenQueryingTheirOwnUserId(String role) throws Exception {
        for (long userId : List.of(9L, 33L, 99999L)) {
            var request = get("/api/v1/wallets/user/" + userId);
            if (!role.equals("anonymous")) request.header("Authorization", "Bearer " + role);
            mvc.perform(request).andExpect(status().is(role.equals("anonymous") ? 401 : 403));
        }
        assertThat(wallets.count()).isEqualTo(2); assertThat(ledger.count()).isEqualTo(2);
    }
    @ParameterizedTest @ValueSource(strings = {"ADMIN", "CUSTOMER", "DRIVER", "RESTAURANT"})
    void noUserRoleCanCallLegacyMoneyMovementEndpoints(String role) throws Exception {
        for (String path : List.of("/api/v1/wallet-transactions/deposit", "/api/v1/wallet-transactions/withdraw",
                "/api/v1/payment/initiate", "/api/v1/payment/refund", "/api/v1/payment/cod/delivery"))
            mvc.perform(post(path).header("Authorization", "Bearer " + role).param("walletId", "" + ownWallet).param("amount", "10"))
                    .andExpect(status().isForbidden());
        assertThat(ledger.count()).isEqualTo(2);
        assertThat(wallets.findById(ownWallet).orElseThrow().getBalance()).isEqualByComparingTo("100");
        assertThat(wallets.findById(foreignWallet).orElseThrow().getBalance()).isEqualByComparingTo("200");
    }
    @Test void anAdditionalFilterCannotEscapeTheWalletBasePredicate() {
        var rows = transactions.getWalletTransactionsByWalletIdWithSpec(ownWallet,
                (root, query, cb) -> cb.equal(root.get("wallet").get("id"), foreignWallet), org.springframework.data.domain.PageRequest.of(0, 20));
        assertThat(rows.getMeta().getTotal()).isZero();
        assertThat((List<?>) rows.getResult()).isEmpty();
    }
    @Test void simultaneousFirstWalletReadsBothReturnOneZeroBalanceWallet() throws Exception {
        ledger.deleteAll(); wallets.deleteAll();
        var proxy = (org.springframework.aop.framework.Advised) wallets;
        var firstRead = new java.util.concurrent.CyclicBarrier(2); var createRead = new java.util.concurrent.CyclicBarrier(2);
        var visits = new java.util.concurrent.atomic.AtomicInteger();
        org.aopalliance.intercept.MethodInterceptor gate = call -> {
            Object value = call.proceed();
            if (call.getMethod().getName().equals("findByUserId")) {
                int visit = visits.incrementAndGet();
                if (visit <= 2) firstRead.await(10, java.util.concurrent.TimeUnit.SECONDS);
                else if (visit <= 4) createRead.await(10, java.util.concurrent.TimeUnit.SECONDS);
            }
            return value;
        };
        proxy.addAdvice(0, gate);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> getWallet = () -> mvc.perform(get("/api/v1/wallets/my-wallet")
                    .header("Authorization", "Bearer CUSTOMER")).andReturn().getResponse().getStatus();
            var a = pool.submit(getWallet); var b = pool.submit(getWallet);
            assertThat(List.of(a.get(30, java.util.concurrent.TimeUnit.SECONDS), b.get(30, java.util.concurrent.TimeUnit.SECONDS))).containsOnly(200);
        } finally {
            pool.shutdownNow();
            try { if (!pool.awaitTermination(15, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("Fixture workers did not stop"); }
            finally { proxy.removeAdvice(gate); }
        }
        assertThat(wallets.count()).isOne(); assertThat(wallets.findByUserId(9L).orElseThrow().getBalance()).isZero();
        assertThat(ledger.count()).isZero();
    }
}
