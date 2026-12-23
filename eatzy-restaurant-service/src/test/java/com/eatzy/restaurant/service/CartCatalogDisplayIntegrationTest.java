package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.common.dto.CartCatalogBatch;
import com.eatzy.restaurant.controller.CartCatalogDisplayController;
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
class CartCatalogDisplayIntegrationTest {
    @Autowired RestaurantRepository restaurants;
    @Autowired DishRepository dishes;
    @Autowired MenuOptionRepository options;
    @Autowired MenuOptionGroupRepository groups;
    @Autowired EntityManager entityManager;

    @Test
    void oneHundredRestaurantsAndDishesUseExactlyThreeFlatQueries() throws Exception {
        var restaurantIds = new ArrayList<Long>();
        var dishIds = new ArrayList<Long>();
        var optionIds = new ArrayList<Long>();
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
            var group =
                    groups.saveAndFlush(
                            MenuOptionGroup.builder()
                                    .dish(dish)
                                    .groupName("Synthetic size")
                                    .minChoices(0)
                                    .maxChoices(1)
                                    .build());
            optionIds.add(
                    options.saveAndFlush(
                                    MenuOption.builder()
                                            .menuOptionGroup(group)
                                            .name("Synthetic option")
                                            .priceAdjustment(BigDecimal.ONE)
                                            .isAvailable(true)
                                            .build())
                            .getId());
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
                new CartCatalogDisplayController(restaurants, dishes, options)
                        .display(new CartCatalogBatch.Request(restaurantIds, dishIds, optionIds));
        assertThat(batch.restaurants()).hasSize(100);
        assertThat(batch.dishes()).hasSize(100);
        assertThat(stats.getPrepareStatementCount()).isEqualTo(3);
        var json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(batch);
        assertThat(json).doesNotContain("ownerId", "hibernateLazyInitializer", "commissionRate");
        assertThat(stats.getPrepareStatementCount()).isEqualTo(3);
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
                new CartCatalogDisplayController(restaurants, dishes, options)
                        .display(new CartCatalogBatch.Request(List.of(), List.of(), List.of()));
        assertThat(result.restaurants()).isEmpty();
        assertThat(result.dishes()).isEmpty();
        assertThat(stats.getPrepareStatementCount()).isZero();
    }
}
