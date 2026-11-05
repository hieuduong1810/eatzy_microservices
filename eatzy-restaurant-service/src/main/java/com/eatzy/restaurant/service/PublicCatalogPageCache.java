package com.eatzy.restaurant.service;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.github.benmanes.caffeine.cache.*;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.Duration;

/** Only small, unfiltered public pages. Ownership/quote/financial reads never use this cache. */
@Service
public class PublicCatalogPageCache {
    private final RestaurantService restaurants;
    private final Cache<Integer, ResultPaginationDTO> pages =
            Caffeine.newBuilder().maximumSize(4).expireAfterWrite(Duration.ofSeconds(2)).build();

    public PublicCatalogPageCache(RestaurantService restaurants) {
        this.restaurants = restaurants;
    }

    public ResultPaginationDTO page(Pageable pageable) {
        if (pageable.getPageSize() != 20 || pageable.getSort().isSorted())
            return restaurants.getAllRestaurants(null, pageable);
        return pages.get(
                pageable.getPageNumber(), ignored -> restaurants.getAllRestaurants(null, pageable));
    }
}
