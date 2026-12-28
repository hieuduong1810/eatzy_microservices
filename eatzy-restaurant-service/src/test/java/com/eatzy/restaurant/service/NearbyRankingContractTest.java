package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.restaurant.designpattern.strategy.ranking.GuestRankingStrategy;
import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.dto.res.ResRestaurantMagazineDTO;
import com.eatzy.restaurant.mapper.RestaurantMapper;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

class NearbyRankingContractTest {
    @Test
    void batchingPreservesDrivingDistanceOrderAndTheConfiguredCutoff() {
        var routes = mock(DrivingDistanceBatch.class);
        var mapper = mock(RestaurantMapper.class);
        var restaurants =
                java.util.stream.LongStream.rangeClosed(1, 3)
                        .mapToObj(
                                id ->
                                        Restaurant.builder()
                                                .id(id)
                                                .latitude(BigDecimal.ONE)
                                                .longitude(BigDecimal.TEN)
                                                .build())
                        .toList();
        when(routes.lookup(restaurants, BigDecimal.ZERO, BigDecimal.ZERO))
                .thenReturn(
                        Map.of(
                                1L,
                                new BigDecimal("4"),
                                2L,
                                BigDecimal.ONE,
                                3L,
                                new BigDecimal("11")));
        when(mapper.convertToRankingDTO(any()))
                .thenAnswer(
                        invocation -> {
                            var dto = new ResRestaurantMagazineDTO();
                            dto.setId(((Restaurant) invocation.getArgument(0)).getId());
                            return dto;
                        });
        var result =
                new GuestRankingStrategy(mapper, routes, new RankingRadius(key -> Map.of()))
                        .calculateAndSort(restaurants, BigDecimal.ZERO, BigDecimal.ZERO, null);
        var wider = new RankingRadius(key -> Map.of("configValue", "12"));
        assertThat(new GuestRankingStrategy(mapper, routes, wider)
                        .calculateAndSort(restaurants, BigDecimal.ZERO, BigDecimal.ZERO, null))
                .extracting(ResRestaurantMagazineDTO::getId).containsExactly(2L, 1L, 3L);
        assertThat(result).extracting(ResRestaurantMagazineDTO::getId).containsExactly(2L, 1L);
        assertThat(result)
                .extracting(ResRestaurantMagazineDTO::getDistance)
                .containsExactly(BigDecimal.ONE, new BigDecimal("4"));
        verify(routes, times(2)).lookup(restaurants, BigDecimal.ZERO, BigDecimal.ZERO);
    }
}
