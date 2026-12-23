package com.eatzy.cart.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.cart.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.cart.domain.*;
import com.eatzy.cart.mapper.CartMapper;
import com.eatzy.cart.repository.*;
import com.eatzy.common.dto.CartCatalogBatch;

import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.math.BigDecimal;
import java.util.*;

@SpringJUnitConfig(CartWriteIntegrationTest.Config.class)
class CartReadBatchIntegrationTest {
    @Autowired CartRepository carts;
    @Autowired EventOutboxRepository outbox;
    @Autowired CartService service;
    @Autowired CartReadBatchReader reader;
    @Autowired RestaurantServiceClient restaurant;
    @Autowired CartMapper mapper;
    @Autowired EntityManagerFactory factory;
    CartMapper actual;
    org.hibernate.stat.Statistics stats;

    @BeforeEach
    void setup() {
        outbox.deleteAll();
        carts.deleteAll();
        reset(restaurant, mapper);
        actual = new CartMapper(restaurant, new CartDisplayLoader(restaurant));
        stats = factory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        var jwt =
                org.springframework.security.oauth2.jwt.Jwt.withTokenValue("synthetic")
                        .header("alg", "none")
                        .claim("user", Map.of("id", 42L))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new org.springframework.security.authentication
                                .UsernamePasswordAuthenticationToken(jwt, "unused", List.of()));
        doAnswer(
                        inv -> {
                            long sql = stats.getPrepareStatementCount();
                            var result = actual.convertBatch(inv.getArgument(0));
                            assertThat(stats.getPrepareStatementCount()).isEqualTo(sql);
                            return result;
                        })
                .when(mapper)
                .convertBatch(anyList());
        doAnswer(inv -> actual.convertToResCartDTO(inv.getArgument(0)))
                .when(mapper)
                .convertToResCartDTO(any());
        when(restaurant.cartDisplay(any()))
                .thenAnswer(
                        inv -> {
                            assertThat(
                                            org.springframework.transaction.support
                                                    .TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            CartCatalogBatch.Request r = inv.getArgument(0);
                            return new CartCatalogBatch(
                                    r.restaurantIds().stream()
                                            .map(
                                                    id ->
                                                            new CartCatalogBatch.Restaurant(
                                                                    id,
                                                                    "Synthetic restaurant",
                                                                    "Synthetic address",
                                                                    null,
                                                                    "ACTIVE"))
                                            .toList(),
                                    r.dishIds().stream()
                                            .map(
                                                    id ->
                                                            new CartCatalogBatch.Dish(
                                                                    id,
                                                                    id / 10,
                                                                    "Synthetic dish",
                                                                    BigDecimal.TEN,
                                                                    null))
                                            .toList(),
                                    r.optionIds().stream()
                                            .map(
                                                    id ->
                                                            new CartCatalogBatch.Option(
                                                                    id,
                                                                    id / 100,
                                                                    "Synthetic option",
                                                                    BigDecimal.ONE))
                                            .toList());
                        });
    }

    @AfterEach
    void clean() {
        outbox.deleteAll();
        carts.deleteAll();
        SecurityContextHolder.clearContext();
    }

    Cart fixture(long customer, long restaurantId, int itemCount, int optionCount) {
        var cart = Cart.builder().customerId(customer).restaurantId(restaurantId).build();
        for (int i = 0; i < itemCount; i++) {
            long dish = restaurantId * 10 + i;
            var item = CartItem.builder().cart(cart).dishId(dish).quantity(2).build();
            for (int j = 1; j <= optionCount; j++)
                item.getCartItemOptions()
                        .add(
                                CartItemOption.builder()
                                        .cartItem(item)
                                        .menuOptionId(dish * 100 + j)
                                        .build());
            cart.getCartItems().add(item);
        }
        return carts.saveAndFlush(cart);
    }

    @Test
    void oneHundredCartsUseAtMostFiveSqlAndOneCatalogRpc() throws Exception {
        for (int i = 0; i < 100; i++) fixture(42, 1000 + i, 2, 2);
        stats.clear();
        var result = service.getAllCarts(null, PageRequest.of(0, 100));
        assertThat((List<?>) result.getResult()).hasSize(100);
        assertThat(result.getMeta().getTotal()).isEqualTo(100);
        assertThat(stats.getPrepareStatementCount()).isBetween(4L, 5L);
        verify(restaurant, times(1)).cartDisplay(any());
        verify(restaurant, never()).getDishById(any());
        verify(restaurant, never()).getMenuOptionById(any());
    }

    @Test
    void scopedFilterCannotReadAnotherCustomer() throws Exception {
        fixture(42, 1000, 1, 0);
        fixture(99, 1001, 1, 0);
        var filter =
                (org.springframework.data.jpa.domain.Specification<Cart>)
                        (root, q, cb) ->
                                cb.or(
                                        cb.equal(root.get("customerId"), 99L),
                                        cb.equal(root.get("restaurantId"), 1000L));
        var result = service.getAllCarts(filter, PageRequest.of(0, 20));
        assertThat(result.getMeta().getTotal()).isEqualTo(1);
    }

    @Test
    void arraysAboveOneHundredFailBeforeHydrationOrRpc() throws Exception {
        for (int i = 0; i < 101; i++) fixture(42, 1000 + i, 0, 0);
        stats.clear();
        assertThatThrownBy(() -> service.getMyCarts()).hasMessageContaining("413");
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
        verifyNoInteractions(restaurant);
    }

    @Test
    void oversizedHistoricalGraphFailsBeforeHydration() throws Exception {
        var cart = fixture(42, 1000, 1001, 0);
        stats.clear();
        assertThatThrownBy(() -> service.getCartById(cart.getId())).hasMessageContaining("413");
        assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(3);
        verifyNoInteractions(restaurant);
    }

    @Test
    void unavailableCatalogNeverReturnsAFreeCart() throws Exception {
        var cart = fixture(42, 1000, 1, 1);
        doReturn(null).when(restaurant).cartDisplay(any());
        assertThatThrownBy(() -> service.getCartById(cart.getId())).hasMessageContaining("503");
        assertThat(carts.count()).isEqualTo(1);
    }

    @Test
    void unrelatedOrDuplicateCatalogIdentityIsRejected() throws Exception {
        var cart = fixture(42, 1000, 1, 0);
        var store = new CartCatalogBatch.Restaurant(1000L, "Synthetic", null, null, null);
        doReturn(new CartCatalogBatch(List.of(store, store), List.of(), List.of()))
                .when(restaurant)
                .cartDisplay(any());
        assertThatThrownBy(() -> service.getCartById(cart.getId())).hasMessageContaining("503");
    }

    @Test
    void itemAndOptionPricesRemainExact() throws Exception {
        var cart = fixture(42, 1000, 1, 2);
        var dto = service.getCartById(cart.getId());
        assertThat(dto.getCartTotal()).isEqualByComparingTo("24");
        assertThat(dto.getCartItems().get(0).getTotalPrice()).isEqualByComparingTo("24");
    }

    @Test
    void emptyReadMakesNoCatalogCalls() throws Exception {
        assertThat(service.getMyCarts()).isEmpty();
        verifyNoInteractions(restaurant);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"GET", "DELETE"})
    void httpCannotReadOrDeleteAnotherCustomersCart(String method) throws Exception {
        var cart = fixture(99, 1000, 1, 0);
        var mvc =
                org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                                new com.eatzy.cart.controller.CartController(service))
                        .setControllerAdvice(
                                new com.eatzy.common.exception.GlobalException(),
                                new com.eatzy.common.config.FormatRestResponse())
                        .build();
        mvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
                                org.springframework.http.HttpMethod.valueOf(method),
                                "/api/v1/carts/" + cart.getId()))
                .andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                                .isForbidden());
        assertThat(carts.count()).isEqualTo(1);
        verifyNoInteractions(restaurant);
    }

    @Test
    void httpOwnedCartHasAnAcyclicWireResponseWithExactPrice() throws Exception {
        var cart = fixture(42, 1000, 1, 2);
        var mvc =
                org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                                new com.eatzy.cart.controller.CartController(service))
                        .setControllerAdvice(
                                new com.eatzy.common.exception.GlobalException(),
                                new com.eatzy.common.config.FormatRestResponse())
                        .build();
        var json =
                mvc.perform(
                                org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                        .get("/api/v1/carts/" + cart.getId()))
                        .andExpect(
                                org.springframework.test.web.servlet.result.MockMvcResultMatchers
                                        .status()
                                        .isOk())
                        .andExpect(
                                org.springframework.test.web.servlet.result.MockMvcResultMatchers
                                        .jsonPath("$.data.cartTotal")
                                        .value(24))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(json)
                .doesNotContain("hibernateLazyInitializer", "version", "cartItemOptions.cartItem");
    }
}
