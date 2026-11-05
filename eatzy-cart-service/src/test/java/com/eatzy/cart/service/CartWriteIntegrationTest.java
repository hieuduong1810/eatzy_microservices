package com.eatzy.cart.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.cart.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.cart.domain.*;
import com.eatzy.cart.dto.req.ReqCartDTO;
import com.eatzy.cart.dto.res.ResCartDTO;
import com.eatzy.cart.kafka.*;
import com.eatzy.cart.mapper.CartMapper;
import com.eatzy.cart.repository.*;

import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;

import javax.sql.DataSource;

@SpringJUnitConfig(CartWriteIntegrationTest.Config.class)
class CartWriteIntegrationTest {
    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = CartRepository.class)
    @Import({
        CartService.class,
        CartWriteCommands.class,
        CartReadBatchReader.class,
        CartEventProducer.class,
        DurableEvents.class
    })
    static class Config {
        @Bean
        com.fasterxml.jackson.databind.ObjectMapper json() {
            return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        }

        @Bean
        CartMapper mapper() {
            return mock(CartMapper.class);
        }

        @Bean
        RestaurantServiceClient restaurant() {
            return mock(RestaurantServiceClient.class);
        }

        @Bean
        DataSource dataSource() {
            return "true".equals(System.getenv("EATZY_AUDIT_MARIADB"))
                    ? new DriverManagerDataSource(
                            "jdbc:mariadb://127.0.0.1:13317/eatzy_audit",
                            "audit",
                            "audit-local-only")
                    : new DriverManagerDataSource(
                            "jdbc:h2:mem:cart-writes;DB_CLOSE_DELAY=-1", "sa", "");
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource source) {
            var f = new LocalContainerEntityManagerFactoryBean();
            f.setDataSource(source);
            f.setPackagesToScan("com.eatzy.cart.domain");
            f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            f.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
            return f;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }
    }

    @Autowired CartService service;
    @Autowired CartWriteCommands writes;
    @Autowired CartRepository carts;
    @Autowired EventOutboxRepository outbox;
    @Autowired CartMapper mapper;
    @Autowired RestaurantServiceClient restaurant;
    @MockitoSpyBean CartEventProducer producer;

    @BeforeEach
    void setup() {
        outbox.deleteAll();
        carts.deleteAll();
        reset(mapper, restaurant, producer);
        var jwt =
                org.springframework.security.oauth2.jwt.Jwt.withTokenValue("synthetic")
                        .header("alg", "none")
                        .claim("user", Map.of("id", 42L))
                        .build();
        org.springframework.security.core.context.SecurityContextHolder.getContext()
                .setAuthentication(
                        new org.springframework.security.authentication
                                .UsernamePasswordAuthenticationToken(jwt, "unused", List.of()));
        when(restaurant.quote(eq(2L), anyMap()))
                .thenAnswer(
                        inv -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            Map<String, Object> request = inv.getArgument(1);
                            var items = (List<?>) request.get("items");
                            var row = (Map<?, ?>) items.get(0);
                            int quantity = ((Number) row.get("quantity")).intValue();
                            return Map.of(
                                    "items",
                                    List.of(
                                            Map.of(
                                                    "dishId",
                                                    3L,
                                                    "quantity",
                                                    quantity,
                                                    "price",
                                                    10,
                                                    "options",
                                                    List.of())),
                                    "totalAmount",
                                    10 * quantity);
                        });
        when(restaurant.getRestaurantById(2L))
                .thenAnswer(
                        inv -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            return Map.of("restaurantTypes", List.of(Map.of("id", 7L)));
                        });
        when(mapper.convertQuotedCart(any(), anyMap(), any()))
                .thenAnswer(
                        inv -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            Cart cart = inv.getArgument(0);
                            assertThat(carts.findById(cart.getId())).isPresent();
                            assertThat(outbox.count()).isEqualTo(1);
                            return ResCartDTO.builder().id(cart.getId()).build();
                        });
    }

    @AfterEach
    void clean() {
        outbox.deleteAll();
        carts.deleteAll();
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    ReqCartDTO request(int quantity) {
        return ReqCartDTO.builder()
                .restaurant(new ReqCartDTO.Restaurant(2L))
                .cartItems(
                        List.of(
                                ReqCartDTO.CartItem.builder()
                                        .dish(new ReqCartDTO.CartItem.Dish(3L))
                                        .quantity(quantity)
                                        .build()))
                .build();
    }

    @Test
    void commitsReplacementAndIntentBeforeMappingAndNeverCallsNetworkInsideSql() throws Exception {
        var dto = service.saveOrUpdateCart(request(2));
        assertThat(carts.count()).isEqualTo(1);
        assertThat(dto.getId()).isNotNull();
        assertThat(outbox.count()).isEqualTo(1);
        verify(restaurant, times(1)).getRestaurantById(2L);
    }

    @Test
    void displayFailureCannotUndoTheCommittedCart() throws Exception {
        doThrow(new IllegalStateException("synthetic display outage"))
                .when(mapper)
                .convertQuotedCart(any(), anyMap(), any());
        assertThatThrownBy(() -> service.saveOrUpdateCart(request(2)))
                .hasMessageContaining("display outage");
        assertThat(carts.count()).isEqualTo(1);
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    void eventFailureRollsBackBothCartAndChildren() throws Exception {
        doThrow(new IllegalStateException("synthetic outbox failure"))
                .when(producer)
                .publishItemAddedEvent(anyLong(), anyLong(), anyList());
        assertThatThrownBy(() -> service.saveOrUpdateCart(request(2)))
                .hasMessageContaining("outbox failure");
        assertThat(carts.count()).isZero();
        assertThat(outbox.count()).isZero();
    }

    @Test
    void invalidQuantityIsRejectedBeforeSqlOrRemoteCalls() {
        assertThatThrownBy(() -> service.saveOrUpdateCart(request(0)))
                .isInstanceOf(com.eatzy.common.exception.IdInvalidException.class);
        assertThat(carts.count()).isZero();
        verifyNoInteractions(restaurant, mapper);
    }

    @Test
    void emptyReplacementDeletesWithoutAnyRemoteCall() throws Exception {
        writes.replace(42L, 2L, request(2), List.of());
        reset(restaurant, mapper);
        var empty =
                ReqCartDTO.builder()
                        .restaurant(new ReqCartDTO.Restaurant(2L))
                        .cartItems(List.of())
                        .build();
        assertThat(service.saveOrUpdateCart(empty)).isNull();
        assertThat(carts.count()).isZero();
        verifyNoInteractions(restaurant, mapper);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(
            strings = {
                "missing-items",
                "missing-total",
                "empty-items",
                "foreign-dish",
                "wrong-quantity",
                "missing-price",
                "negative-price",
                "extreme-price",
                "unknown-option",
                "duplicate-option",
                "negative-option",
                "missing-options",
                "wrong-total"
            })
    void incompleteOrMismatchedQuoteCannotPersistAnyCart(String kind) {
        var row =
                new HashMap<String, Object>(
                        Map.of("dishId", 3L, "quantity", 2, "price", 10, "options", List.of()));
        var quote = new HashMap<String, Object>(Map.of("items", List.of(row), "totalAmount", 20));
        switch (kind) {
            case "missing-items" -> quote.remove("items");
            case "missing-total" -> quote.remove("totalAmount");
            case "empty-items" -> quote.put("items", List.of());
            case "foreign-dish" -> row.put("dishId", 99L);
            case "wrong-quantity" -> row.put("quantity", 1);
            case "missing-price" -> row.remove("price");
            case "negative-price" -> row.put("price", -1);
            case "extreme-price" -> row.put("price", "1e-1000000000");
            case "unknown-option" -> row.put(
                    "options", List.of(Map.of("id", 9L, "priceAdjustment", 1)));
            case "duplicate-option" -> row.put(
                    "options",
                    List.of(
                            Map.of("id", 9L, "priceAdjustment", 1),
                            Map.of("id", 9L, "priceAdjustment", 1)));
            case "negative-option" -> row.put(
                    "options", List.of(Map.of("id", 9L, "priceAdjustment", -1)));
            case "missing-options" -> row.remove("options");
            default -> quote.put("totalAmount", 0);
        }
        doReturn(quote).when(restaurant).quote(anyLong(), anyMap());
        assertThatThrownBy(() -> service.saveOrUpdateCart(request(2))).hasMessageContaining("503");
        assertThat(carts.count()).isZero();
        assertThat(outbox.count()).isZero();
        verifyNoInteractions(mapper);
        verify(restaurant, never()).getRestaurantById(anyLong());
    }
}
