package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.common.dto.OrderCatalogBatch;
import com.eatzy.restaurant.controller.OrderCatalogDisplayController;
import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.repository.*;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@SpringJUnitConfig(StockReservationIntegrationTest.Config.class)
@Transactional
class OrderCatalogDisplayIntegrationTest {
    @Autowired RestaurantRepository restaurants;
    @Autowired DishRepository dishes;
    @Autowired EntityManager entityManager;

    @Test
    void oneHundredRestaurantsAndDishesUseExactlyTwoFlatQueries() throws Exception {
        var restaurantIds = new ArrayList<Long>();
        var dishIds = new ArrayList<Long>();
        for (int i = 0; i < 100; i++) {
            var restaurant =
                    restaurants.saveAndFlush(
                            Restaurant.builder()
                                    .name("Synthetic restaurant")
                                    .slug(UUID.randomUUID().toString())
                                    .build());
            restaurantIds.add(restaurant.getId());
            var dish =
                    dishes.saveAndFlush(
                            Dish.builder()
                                    .name("Synthetic dish")
                                    .restaurant(restaurant)
                                    .price(BigDecimal.TEN)
                                    .build());
            dishIds.add(dish.getId());
        }
        entityManager.clear();
        var stats =
                entityManager
                        .getEntityManagerFactory()
                        .unwrap(org.hibernate.SessionFactory.class)
                        .getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        var batch =
                new OrderCatalogDisplayController(restaurants, dishes)
                        .display(new OrderCatalogBatch.Request(restaurantIds, dishIds));
        assertThat(batch.restaurants()).hasSize(100);
        assertThat(batch.dishes()).hasSize(100);
        assertThat(stats.getPrepareStatementCount()).isEqualTo(2);
        var json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(batch);
        assertThat(json).doesNotContain("ownerId", "hibernateLazyInitializer", "commissionRate");
        assertThat(stats.getPrepareStatementCount()).isEqualTo(2);
    }

    @Test
    void emptyBatchDoesNotQueryDatabase() {
        var stats =
                entityManager
                        .getEntityManagerFactory()
                        .unwrap(org.hibernate.SessionFactory.class)
                        .getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        var result =
                new OrderCatalogDisplayController(restaurants, dishes)
                        .display(new OrderCatalogBatch.Request(List.of(), List.of()));
        assertThat(result.restaurants()).isEmpty();
        assertThat(result.dishes()).isEmpty();
        assertThat(stats.getPrepareStatementCount()).isZero();
    }
}
