package com.eatzy.restaurant.ops.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.ops.domain.OpeningHours;

import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.*;
import java.util.*;

class StoreViewsTest {
    final DriverManagerDataSource source =
            new DriverManagerDataSource("jdbc:h2:mem:views;MODE=MariaDB;NON_KEYWORDS=DAY,HOUR;DB_CLOSE_DELAY=-1", "sa", "");
    final JdbcTemplate jdbc = new JdbcTemplate(source);
    final OpsService ops = mock(OpsService.class);
    // 23:30 in Vietnam
    final StoreViews views =
            new StoreViews(source, ops, Clock.fixed(Instant.parse("2026-12-28T16:30:00Z"), ZoneOffset.UTC));

    @BeforeEach
    void setup() {
        jdbc.execute("drop table if exists store_view_hourly");
        jdbc.execute("create table store_view_hourly (restaurant_id bigint, day date, hour int, is_open int, views int,"
                + " primary key (restaurant_id, day, hour, is_open))");
    }

    Restaurant shop(String status) {
        return Restaurant.builder().id(5L).status(status).build();
    }

    List<Map<String, Object>> rows() {
        return jdbc.queryForList("select hour, is_open, views from store_view_hourly order by is_open");
    }

    @Test
    void oneVisitCountsOnceAndIsClosedOutsideTheOpeningHours() {
        when(ops.listHours(5L)).thenReturn(List.of(new OpeningHours()));
        when(ops.isOpenAt(eq(5L), eq(LocalDateTime.of(2026, 12, 28, 23, 30)))).thenReturn(false);
        views.opened(shop("OPEN"), 1L);
        views.opened(shop("OPEN"), 1L);
        views.opened(shop("OPEN"), 2L);
        views.opened(shop("OPEN"), null);
        assertThat(rows()).hasSize(1);
        assertThat(rows().get(0).values()).containsExactly(23, 0, 3);
    }

    @Test
    void theSwitchOfTheOwnerDecidesWhenThereAreNoOpeningHours() {
        views.opened(shop("OPEN"), 1L);
        views.opened(shop("CLOSED"), 2L);
        assertThat(rows()).extracting(row -> row.get("IS_OPEN")).containsExactly(0, 1);
    }

    @Test
    void aFailureNeverReachesTheCustomer() {
        jdbc.execute("drop table store_view_hourly");
        views.opened(shop("OPEN"), 1L);
    }
}
