package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.dto.ResultPaginationDTO;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.*;

class PublicCatalogPageCacheTest {
    @Test
    void smallPublicPageReusesOneSnapshotButLargeOrSortedPagesBypassCache() {
        var restaurants = mock(RestaurantService.class);
        var cache = new PublicCatalogPageCache(restaurants);
        var page = PageRequest.of(0, 20);
        var result = new ResultPaginationDTO();
        when(restaurants.getAllRestaurants(null, page)).thenReturn(result);
        assertThat(cache.page(page)).isSameAs(result);
        assertThat(cache.page(page)).isSameAs(result);
        verify(restaurants, times(1)).getAllRestaurants(null, page);
        var large = PageRequest.of(0, 100);
        cache.page(large);
        cache.page(large);
        verify(restaurants, times(2)).getAllRestaurants(null, large);
        var sorted = PageRequest.of(0, 20, Sort.by("name"));
        cache.page(sorted);
        cache.page(sorted);
        verify(restaurants, times(2)).getAllRestaurants(null, sorted);
    }
}
