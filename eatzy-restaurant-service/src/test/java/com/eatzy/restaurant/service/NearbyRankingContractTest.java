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
    void batchingPreservesDrivingDistanceOrderAndTenKilometerCutoff() {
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
                new GuestRankingStrategy(mapper, routes)
                        .calculateAndSort(restaurants, BigDecimal.ZERO, BigDecimal.ZERO, null);
        assertThat(result).extracting(ResRestaurantMagazineDTO::getId).containsExactly(2L, 1L);
        assertThat(result)
                .extracting(ResRestaurantMagazineDTO::getDistance)
                .containsExactly(BigDecimal.ONE, new BigDecimal("4"));
        verify(routes, times(1)).lookup(restaurants, BigDecimal.ZERO, BigDecimal.ZERO);
    }
}
