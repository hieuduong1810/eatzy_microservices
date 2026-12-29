package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.repository.*;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;

@SpringJUnitConfig(StockReservationIntegrationTest.Config.class)
class MenuReadIntegrationTest {
    @Autowired RestaurantRepository restaurants;
    @Autowired DishRepository dishes;
    @Autowired DishCategoryRepository categories;
    @Autowired MenuOptionGroupRepository groups;
    @Autowired MenuOptionRepository options;
    @Autowired PlatformTransactionManager manager;
    @Autowired EntityManagerFactory emf;

    @BeforeEach
    void clean() {
        options.deleteAll();
        groups.deleteAll();
        dishes.deleteAll();
        categories.deleteAll();
        restaurants.deleteAll();
    }

    @AfterEach
    void removeFixture() {
        clean();
    }

    @Test
    void thirtyDishesWithOptionsUseFiveQueriesAndCacheHitsUseNoDatabase() {
        var restaurant =
                restaurants.saveAndFlush(
                        Restaurant.builder().name("Synthetic menu").slug("menu-batch").build());
        var category =
                categories.saveAndFlush(
                        DishCategory.builder()
                                .name("Category")
                                .slug("category-menu")
                                .restaurant(restaurant)
                                .displayOrder(1)
                                .build());
        for (int n = 0; n < 30; n++) {
            var dish =
                    dishes.saveAndFlush(
                            Dish.builder()
                                    .name("Dish " + n)
                                    .restaurant(restaurant)
                                    .category(n == 0 ? null : category)
                                    .price(BigDecimal.TEN)
                                    .availabilityQuantity(5)
                                    .build());
            var group =
                    groups.saveAndFlush(
                            MenuOptionGroup.builder()
                                    .dish(dish)
                                    .groupName("Size")
                                    .minChoices(1)
                                    .maxChoices(1)
                                    .build());
            options.saveAndFlush(
                    MenuOption.builder()
                            .menuOptionGroup(group)
                            .name("Regular")
                            .priceAdjustment(BigDecimal.ZERO)
                            .isAvailable(true)
                            .build());
        }
        var service =
                new MenuReadService(restaurants, categories, dishes, groups, options,
                        org.mockito.Mockito.mock(com.eatzy.restaurant.ops.service.CookablePortions.class), manager);
        var stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            var menu = service.menu(restaurant.getId());
            assertThat(menu.getDishes()).hasSize(2);
            assertThat(menu.getDishes().stream().mapToInt(c -> c.getDishes().size()).sum())
                    .isEqualTo(30);
            assertThat(
                            menu.getDishes()
                                    .get(0)
                                    .getDishes()
                                    .get(0)
                                    .getMenuOptionGroups()
                                    .get(0)
                                    .getMenuOptions())
                    .hasSize(1);
            assertThat(stats.getPrepareStatementCount()).isEqualTo(5);
            stats.clear();
            assertThat(service.menu(restaurant.getId())).isSameAs(menu);
            assertThat(stats.getPrepareStatementCount()).isZero();
        } finally {
            stats.setStatisticsEnabled(false);
        }
    }
}
