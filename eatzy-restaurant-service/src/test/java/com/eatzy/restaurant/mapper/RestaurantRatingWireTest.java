package com.eatzy.restaurant.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import com.eatzy.restaurant.domain.Restaurant;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class RestaurantRatingWireTest {
    private final RestaurantMapper mapper = new RestaurantMapper();

    @Test
    void detailCarriesTheSameRatingDistributionAsThePersistedProjection() throws Exception {
        var restaurant = Restaurant.builder().id(1L).name("Renamed restaurant")
                .averageRating(new BigDecimal("4.50"))
                .oneStarCount(1).twoStarCount(2).threeStarCount(7)
                .fourStarCount(36).fiveStarCount(74).build();
        var wire = new ObjectMapper().valueToTree(mapper.convertToDTO(restaurant));
        assertThat(wire.path("reviewCount").asInt()).isEqualTo(120);
        assertThat(wire.path("averageRating").decimalValue()).isEqualByComparingTo("4.50");
        assertThat(wire.path("oneStarCount").asInt()).isEqualTo(1);
        assertThat(wire.path("twoStarCount").asInt()).isEqualTo(2);
        assertThat(wire.path("threeStarCount").asInt()).isEqualTo(7);
        assertThat(wire.path("fourStarCount").asInt()).isEqualTo(36);
        assertThat(wire.path("fiveStarCount").asInt()).isEqualTo(74);
    }

    @Test
    void emptyLegacyCountersProduceAnExplicitZeroDistribution() {
        var wire = new ObjectMapper().valueToTree(mapper.convertToDTO(Restaurant.builder().build()));
        for (String field : new String[]{"reviewCount", "oneStarCount", "twoStarCount",
                "threeStarCount", "fourStarCount", "fiveStarCount"}) {
            assertThat(wire.path(field).isInt()).as(field).isTrue();
            assertThat(wire.path(field).asInt()).as(field).isZero();
        }
    }
}
