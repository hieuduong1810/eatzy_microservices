package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.repository.*;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.math.BigDecimal;
import java.util.*;

@SpringJUnitConfig(NearbyCandidateReaderIntegrationTest.Config.class)
class NearbyCandidateReaderIntegrationTest {
    @Autowired NearbyCandidateReader reader;
    @Autowired RestaurantRepository restaurants;
    @Autowired RestaurantTypeRepository types;
    @Autowired EntityManagerFactory emf;

    @BeforeEach
    @AfterEach
    void clean() {
        restaurants.deleteAll();
        types.deleteAll();
    }

    void seed(int count) {
        var type =
                types.saveAndFlush(
                        RestaurantType.builder()
                                .name("Synthetic type")
                                .slug("nearby-type")
                                .build());
        List<Restaurant> rows = new ArrayList<>();
        for (int index = 0; index < count; index++)
            rows.add(
                    Restaurant.builder()
                            .name("Synthetic " + index)
                            .slug("nearby-" + index)
                            .status("OPEN")
                            .latitude(BigDecimal.ONE)
                            .longitude(BigDecimal.TEN)
                            .restaurantTypes(List.of(type))
                            .build());
        restaurants.saveAllAndFlush(rows);
    }

    @Test
    void twoHundredCandidatesMaterializeTypesInThreeQueriesWithoutLazyReadAfterward() {
        seed(200);
        var stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            var rows =
                    reader.read(
                            (root, query, builder) -> builder.equal(root.get("status"), "OPEN"));
            assertThat(rows).hasSize(200);
            assertThat(stats.getPrepareStatementCount()).isEqualTo(3);
            stats.clear();
            assertThat(rows.stream().mapToInt(r -> r.getRestaurantTypes().size()).sum())
                    .isEqualTo(200);
            assertThat(rows.get(0).getDishes()).isNull();
            assertThat(rows.get(0).getRestaurantTypes().get(0).getRestaurants()).isNull();
            assertThat(stats.getPrepareStatementCount()).isZero();
        } finally {
            stats.setStatisticsEnabled(false);
        }
    }

    @Test
    void tooManyCandidatesAreRejectedAfterOneBoundedSelectWithoutCountingHistory() {
        seed(201);
        var stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            assertThatThrownBy(() -> reader.read(null))
                    .hasMessageContaining("Too many nearby matches");
            assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
        } finally {
            stats.setStatisticsEnabled(false);
        }
    }

    @Configuration
    @Import({StockReservationIntegrationTest.Config.class, NearbyCandidateReader.class})
    static class Config {}
}
