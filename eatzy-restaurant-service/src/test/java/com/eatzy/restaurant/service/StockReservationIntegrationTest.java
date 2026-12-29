package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.dto.req.MenuQuoteRequest;
import com.eatzy.restaurant.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManagerFactory;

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

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;

import javax.sql.DataSource;

@SpringJUnitConfig(StockReservationIntegrationTest.Config.class)
class StockReservationIntegrationTest {
    @Autowired StockReservationService service;
    @Autowired StockReservationRepository reservations;
    @Autowired DishRepository dishes;
    @Autowired RestaurantRepository restaurants;
    Restaurant restaurant;
    Dish dish;

    @BeforeEach
    void setup() {
        reservations.deleteAll();
        dishes.deleteAll();
        restaurants.deleteAll();
        restaurant =
                restaurants.saveAndFlush(
                        Restaurant.builder()
                                .name("Test")
                                .slug("stock-test")
                                .status("OPEN")
                                .build());
        dish =
                dishes.saveAndFlush(
                        Dish.builder()
                                .restaurant(restaurant)
                                .name("Dish")
                                .price(new BigDecimal("10"))
                                .availabilityQuantity(3)
                                .build());
    }

    StockReservationService.Request request(int qty) {
        return new StockReservationService.Request(
                restaurant.getId(),
                List.of(new MenuQuoteRequest.Item(dish.getId(), qty, List.of())),
                new BigDecimal("10").multiply(BigDecimal.valueOf(qty)));
    }

    int stock() {
        return dishes.findById(dish.getId()).orElseThrow().getAvailabilityQuantity();
    }

    @Test
    void replayAfterLostResponseReservesOnlyOnce() {
        service.reserve(1L, request(2));
        service.reserve(1L, request(2));
        assertThat(stock()).isOne();
        assertThat(reservations.count()).isOne();
    }

    @Test
    void cancellationRestoresExactlyOnce() {
        service.reserve(1L, request(2));
        assertThat(service.release(1L).get("success")).isEqualTo(true);
        service.release(1L);
        assertThat(stock()).isEqualTo(3);
        assertThat(service.reserve(1L, request(2)).get("success")).isEqualTo(false);
    }

    @Test
    void releaseBeforeReserveLeavesTombstone() {
        service.release(1L);
        assertThat(service.reserve(1L, request(2)).get("success")).isEqualTo(false);
        assertThat(stock()).isEqualTo(3);
    }

    @Test
    void consumeDoesNotDeductTwiceOrAllowRefundOfUsedStock() {
        service.reserve(1L, request(2));
        service.consume(1L);
        service.consume(1L);
        assertThat(service.release(1L).get("success")).isEqualTo(false);
        assertThat(stock()).isOne();
    }

    @Test
    void changedOrderPayloadCannotReuseAReservation() {
        service.reserve(1L, request(1));
        assertThatThrownBy(() -> service.reserve(1L, request(2))).hasMessageContaining("409");
        assertThat(stock()).isEqualTo(2);
    }

    @Test
    void changedServerPriceRejectsBeforeAnyDeduction() {
        var old = request(2);
        dish.setPrice(new BigDecimal("11"));
        dishes.saveAndFlush(dish);
        assertThat(service.reserve(1L, old).get("success")).isEqualTo(false);
        assertThat(stock()).isEqualTo(3);
    }

    @Test
    void competingOrdersCannotSellTheLastStockTwice() throws Exception {
        var req = request(2);
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var a =
                    pool.submit(
                            () -> {
                                start.await();
                                return service.reserve(1L, req).get("success");
                            });
            var b =
                    pool.submit(
                            () -> {
                                start.await();
                                return service.reserve(2L, req).get("success");
                            });
            start.countDown();
            assertThat(List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(stock()).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void allDishesRollBackWhenOneCannotBeReserved() {
        var second =
                dishes.saveAndFlush(
                        Dish.builder()
                                .restaurant(restaurant)
                                .name("Second")
                                .price(BigDecimal.ONE)
                                .availabilityQuantity(0)
                                .build());
        var req =
                new StockReservationService.Request(
                        restaurant.getId(),
                        List.of(
                                new MenuQuoteRequest.Item(dish.getId(), 1, List.of()),
                                new MenuQuoteRequest.Item(second.getId(), 1, List.of())),
                        new BigDecimal("11"));
        assertThat(service.reserve(1L, req).get("success")).isEqualTo(false);
        assertThat(stock()).isEqualTo(3);
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = DishRepository.class)
    @Import({
        StockReservationService.class,
        MenuQuoteService.class,
        com.eatzy.restaurant.ops.service.CookablePortions.class,
        com.eatzy.restaurant.ops.service.SoldOutLog.class
    })
    static class Config {
        @Bean
        ObjectMapper json() {
            return new ObjectMapper().findAndRegisterModules();
        }

        @Bean
        DataSource dataSource() {
            var source =
                    "true".equals(System.getenv("EATZY_AUDIT_MARIADB"))
                            ? new DriverManagerDataSource(
                                    "jdbc:mariadb://127.0.0.1:13317/eatzy_audit", "audit", "audit-local-only")
                            : new DriverManagerDataSource(
                                    "jdbc:h2:mem:stock;MODE=MariaDB;NON_KEYWORDS=DAY,HOUR;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
                                    "sa",
                                    "");
            // No entity has these two, so Hibernate does not make them
            var jdbc = new org.springframework.jdbc.core.JdbcTemplate(source);
            jdbc.execute(
                    "create table if not exists dish_sold_out (day date, dish_id bigint, restaurant_id bigint,"
                            + " sold_out_hour int, sold_out_at timestamp, primary key (day, dish_id))");
            jdbc.execute(
                    "create table if not exists store_view_hourly (restaurant_id bigint, day date, hour int,"
                            + " is_open int, views int, primary key (restaurant_id, day, hour, is_open))");
            return source;
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var f = new LocalContainerEntityManagerFactoryBean();
            f.setDataSource(ds);
            f.setPackagesToScan("com.eatzy.restaurant.domain", "com.eatzy.restaurant.ops.domain");
            f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            f.setJpaPropertyMap(
                    Map.of(
                            "hibernate.hbm2ddl.auto",
                            "create-drop",
                            "hibernate.physical_naming_strategy",
                            org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl.class.getName()));
            return f;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory emf) {
            return new JpaTransactionManager(emf);
        }
    }
}
