package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.dto.req.MenuQuoteRequest;
import com.eatzy.restaurant.ops.service.*;
import com.eatzy.restaurant.repository.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;

import javax.sql.DataSource;

/** Two dishes share the noodles: 1000 g, 200 g a portion with 25% waste makes four portions. */
@SpringJUnitConfig(StockReservationIntegrationTest.Config.class)
class IngredientLimitIntegrationTest {
    @Autowired StockReservationService service;
    @Autowired CookablePortions portions;
    @Autowired SoldOutLog soldOut;
    @Autowired StockReservationRepository reservations;
    @Autowired DishRepository dishes;
    @Autowired RestaurantRepository restaurants;
    @Autowired DataSource source;
    JdbcTemplate jdbc;
    Restaurant shop;
    Dish soup, salad, tea;

    @BeforeEach
    void setup() {
        jdbc = new JdbcTemplate(source);
        clear();
        shop = restaurants.saveAndFlush(Restaurant.builder().name("Shop").slug("limit").status("OPEN").build());
        soup = dish("Soup");
        salad = dish("Salad");
        tea = dish("Tea");
        jdbc.update("insert into ingredients (id, restaurant_id, name, active) values (900, ?, 'Noodles', true)", shop.getId());
        jdbc.update("insert into ingredient_stock (ingredient_id, restaurant_id, on_hand_qty) values (900, ?, 1000)", shop.getId());
        for (Dish dish : List.of(soup, salad))
            jdbc.update("insert into dish_ingredients (dish_id, ingredient_id, qty_per_portion, waste_pct) values (?, 900, 200, 0.25)", dish.getId());
        received();
    }

    @AfterEach
    void clear() {
        for (String table : List.of("dish_sold_out", "dish_ingredients", "ingredient_stock", "stock_transactions", "ingredients"))
            jdbc.update("delete from " + table);
        reservations.deleteAll();
        dishes.deleteAll();
        restaurants.deleteAll();
    }

    Dish dish(String name) {
        return dishes.saveAndFlush(Dish.builder().restaurant(shop).name(name).price(BigDecimal.TEN).availabilityQuantity(50).build());
    }

    void received() {
        jdbc.update("insert into stock_transactions (restaurant_id, ingredient_id, type, qty) values (?, 900, 'RECEIPT', 1000)", shop.getId());
    }

    Object order(long id, Dish dish, int quantity) {
        return service.reserve(id, new StockReservationService.Request(shop.getId(),
                List.of(new MenuQuoteRequest.Item(dish.getId(), quantity, List.of())),
                BigDecimal.TEN.multiply(BigDecimal.valueOf(quantity)))).get("success");
    }

    List<Long> soldOutDishes() {
        return jdbc.queryForList("select dish_id from dish_sold_out order by dish_id", Long.class);
    }

    @Test
    void ordersOnTheWayAlreadyTakeTheirIngredients() {
        assertThat(portions.of(List.of(soup.getId(), salad.getId(), tea.getId())))
                .isEqualTo(Map.of(soup.getId(), 4, salad.getId(), 4));
        assertThat(order(1, soup, 3)).isEqualTo(true);
        assertThat(portions.of(List.of(salad.getId()))).isEqualTo(Map.of(salad.getId(), 1));
        assertThat(order(2, salad, 2)).isEqualTo(false);
        service.release(1L);
        assertThat(portions.of(List.of(salad.getId()))).isEqualTo(Map.of(salad.getId(), 4));
    }

    @Test
    void ingredientsThatWereNeverReceivedOrCountedLimitNothing() {
        jdbc.update("delete from stock_transactions");
        jdbc.update("update ingredient_stock set on_hand_qty = -5");
        assertThat(portions.of(List.of(soup.getId()))).isEmpty();
        assertThat(order(1, soup, 30)).isEqualTo(true);
    }

    @Test
    void everyDishOfASharedIngredientIsNotedAsSoldOutAndTakenBackWhenItReturns() {
        order(1, soup, 4);
        assertThat(soldOutDishes()).containsExactly(soup.getId(), salad.getId());
        order(2, tea, 50);
        assertThat(soldOutDishes()).containsExactly(soup.getId(), salad.getId(), tea.getId());
        service.release(1L);
        assertThat(soldOutDishes()).containsExactly(tea.getId());
        jdbc.update("update ingredient_stock set on_hand_qty = 0");
        soldOut.ingredientsChanged(List.of(900L));
        soldOut.ingredientsChanged(List.of(900L));
        assertThat(soldOutDishes()).hasSize(3);
    }

    @Test
    void twoOrdersForDifferentDishesCannotUseTheSameIngredients() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            var start = new CountDownLatch(1);
            Future<Object> a = pool.submit(() -> { start.await(); return order(1, soup, 3); });
            Future<Object> b = pool.submit(() -> { start.await(); return order(2, salad, 3); });
            start.countDown();
            assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
        } finally {
            pool.shutdownNow();
        }
    }
}
