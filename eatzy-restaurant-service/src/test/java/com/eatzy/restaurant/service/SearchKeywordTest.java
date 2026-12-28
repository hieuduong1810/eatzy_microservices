package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.eatzy.restaurant.dto.res.ResRestaurantMagazineDTO;

import org.junit.jupiter.api.Test;

import java.util.List;

class SearchKeywordTest {
    private final RecentSearches searches = new RecentSearches();

    private static ResRestaurantMagazineDTO shop(long id, String name) {
        var dto = new ResRestaurantMagazineDTO();
        dto.setId(id);
        dto.setName(name);
        return dto;
    }

    @Test
    void nothingTypedIsNoSearch() {
        assertThat(SearchKeyword.of(null)).isNull();
        assertThat(SearchKeyword.of("  ")).isNull();
    }

    @Test
    void openingAResultCountsOnceEvenWhenTheSameSearchIsLoadedAgain() {
        var page = List.of(shop(1, "Phở Hai Lúa"), shop(2, "Bún Bò Mệ Sáu"));
        searches.remember(9L, SearchKeyword.of("pho"), page);
        assertThat(searches.clicked(9L, 1L)).isEqualTo("RESTAURANT_CLICKED");
        assertThat(searches.clicked(9L, 2L)).isEqualTo("DISH_CLICKED");
        searches.remember(9L, SearchKeyword.of("PHO "), page);
        assertThat(searches.clicked(9L, 1L)).isNull();
    }

    @Test
    void anotherCustomerOrAnOlderSearchEarnsNothing() {
        searches.remember(9L, SearchKeyword.of("pho"), List.of(shop(1, "Phở Hai Lúa")));
        assertThat(searches.clicked(8L, 1L)).isNull();
        assertThat(searches.clicked(null, 1L)).isNull();
        assertThat(searches.clicked(9L, 3L)).isNull();
        searches.remember(9L, SearchKeyword.of("com"), List.of(shop(3, "Cơm Tấm Cô Ba")));
        assertThat(searches.clicked(9L, 1L)).isNull();
        assertThat(searches.clicked(9L, 3L)).isEqualTo("RESTAURANT_CLICKED");
    }
}
