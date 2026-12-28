package com.eatzy.restaurant.service;

import com.eatzy.restaurant.dto.res.ResRestaurantMagazineDTO;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The last search of each customer, kept for ten minutes, so that opening one of its results counts as a
 * search click. Kept in memory: losing it on a restart only loses two preference points.
 */
@Component
public class RecentSearches {
    private static final String COUNTED = "";

    private record Search(String keyword, Map<Long, String> results) {}

    private final Cache<Long, Search> searches =
            Caffeine.newBuilder().maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(10)).build();

    public void remember(Long userId, SearchKeyword keyword, List<ResRestaurantMagazineDTO> page) {
        if (userId == null || keyword == null || page.isEmpty()) return;
        searches.asMap()
                .compute(
                        userId,
                        (id, old) -> {
                            var search =
                                    old != null && old.keyword().equals(keyword.text())
                                            ? old
                                            : new Search(keyword.text(), new ConcurrentHashMap<>());
                            for (var restaurant : page)
                                search.results()
                                        .putIfAbsent(
                                                restaurant.getId(),
                                                keyword.isIn(restaurant.getName())
                                                        ? "RESTAURANT_CLICKED"
                                                        : "DISH_CLICKED");
                            return search;
                        });
    }

    /** The scoring action the first time a result is opened, null afterwards or when it was not searched. */
    public String clicked(Long userId, Long restaurantId) {
        var search = userId == null ? null : searches.getIfPresent(userId);
        if (search == null) return null;
        String action = search.results().replace(restaurantId, COUNTED);
        return COUNTED.equals(action) ? null : action;
    }
}
