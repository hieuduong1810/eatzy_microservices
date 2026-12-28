package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.repository.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.math.BigDecimal;
import java.util.List;

import javax.sql.DataSource;

/** The comparison is done by MariaDB; H2 has no such collation. Columns use utf8mb4_bin like the real tables. */
@SpringJUnitConfig(NearbyCandidateReaderIntegrationTest.Config.class)
@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_MARIADB", matches = "true")
class SearchKeywordMariaDbTest {
    @Autowired NearbyCandidateReader reader;
    @Autowired RestaurantRepository restaurants;
    @Autowired DishRepository dishes;
    @Autowired DataSource data;

    @BeforeEach
    void seed() {
        clean();
        var sql = new JdbcTemplate(data);
        for (String table : List.of("restaurants", "dishes", "dish_categories"))
            sql.execute("alter table " + table + " modify name varchar(255) character set utf8mb4 collate utf8mb4_bin");
        // The card query is written for the migrated tables; Hibernate names these columns differently here.
        sql.execute("alter table dishes add column if not exists availability_quantity int, add column if not exists image_url varchar(255)");
        sql.execute("alter table dish_categories add column if not exists display_order int");
        shop(sql, "Quán Hai Lúa", "Món nước", "Phở bò tái");
        shop(sql, "Bánh Mì Phố", "Ăn sáng", "Bánh mì đặc biệt");
        shop(sql, "Cơm Tấm Cô Ba", "Đồ uống", "Trà đá");
    }

    @AfterEach
    void clean() {
        var sql = new JdbcTemplate(data);
        sql.update("delete from dishes");
        sql.update("delete from dish_categories");
        restaurants.deleteAll();
    }

    private void shop(JdbcTemplate sql, String name, String category, String dish) {
        long id = restaurants.saveAndFlush(Restaurant.builder().name(name).slug("search-" + name.length()).status("OPEN")
                .latitude(BigDecimal.ONE).longitude(BigDecimal.TEN).build()).getId();
        sql.update("insert into dish_categories(restaurant_id,name) values(?,?)", id, category);
        long categoryId = sql.queryForObject("select max(id) from dish_categories", Long.class);
        sql.update("insert into dishes(restaurant_id,category_id,name,price,availability_quantity,availabilityQuantity) values(?,?,'Món khác',1,5,5),(?,?,?,1,0,0)",
                id, categoryId, id, categoryId, dish);
    }

    private List<String> find(String typed) {
        return reader.read(SearchKeyword.of(typed).matches()).stream().map(Restaurant::getName).toList();
    }

    @Test
    void lettersTypedWithoutMarksFindEveryMarkedForm() {
        assertThat(find("pho")).containsExactly("Quán Hai Lúa", "Bánh Mì Phố");
        assertThat(find("COM TAM")).containsExactly("Cơm Tấm Cô Ba");
        assertThat(find("dac biet")).containsExactly("Bánh Mì Phố");
        assertThat(find("do uong")).containsExactly("Cơm Tấm Cô Ba");
        assertThat(find("tra sua")).isEmpty();
    }

    @Test
    void lettersTypedWithMarksStayExact() {
        assertThat(find("phở")).containsExactly("Quán Hai Lúa");
        assertThat(find("Phố")).containsExactly("Bánh Mì Phố");
        assertThat(find("cơm tam")).containsExactly("Cơm Tấm Cô Ba");
        assertThat(find("cớm")).isEmpty();
    }

    @Test
    void theMatchingDishComesFirstOnTheCard() {
        var search = SearchKeyword.of("pho bo");
        var id = restaurants.findByName("Quán Hai Lúa").orElseThrow().getId();
        assertThat(dishes.magazineDishes(List.of(id), search.loose(), search.exact()))
                .extracting(DishRepository.MagazineDish::getName).containsExactly("Phở bò tái", "Món khác");
        assertThat(dishes.magazineDishes(List.of(id), "%", "%"))
                .extracting(DishRepository.MagazineDish::getName).containsExactly("Món khác", "Phở bò tái");
    }
}
