package com.eatzy.interaction.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.dto.*;
import com.eatzy.interaction.designpattern.adapter.*;
import com.eatzy.interaction.domain.Favorite;
import com.eatzy.interaction.repository.FavoriteRepository;

import org.junit.jupiter.api.*;
import org.springframework.data.domain.*;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.*;

class FavoriteBatchTest {
    FavoriteRepository rows = mock(FavoriteRepository.class);
    AuthServiceClient auth = mock(AuthServiceClient.class);
    RestaurantServiceClient restaurants = mock(RestaurantServiceClient.class);
    FavoriteService service = new FavoriteService(rows, auth, restaurants);

    @BeforeEach
    void login() {
        var jwt =
                Jwt.withTokenValue("test")
                        .header("alg", "RS256")
                        .claim("user", Map.of("id", 1L))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt, List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    List<Favorite> data(int count) {
        return java.util.stream.LongStream.rangeClosed(1, count)
                .mapToObj(
                        id -> {
                            var row = new Favorite();
                            row.setId(id);
                            row.setCustomerId(1L);
                            row.setRestaurantId(id);
                            return row;
                        })
                .toList();
    }

    @Test
    void oneHundredRowsRequireOnlyTwoBatchRpcsAndRetainResponseOrder() {
        var list = data(100);
        when(rows.findByCustomerId(eq(1L), any(Pageable.class))).thenReturn(list);
        when(auth.getUserDisplay(List.of(1L))).thenReturn(List.of(new UserDisplay(1L, "Owner")));
        when(restaurants.getRestaurantDisplay(anyList()))
                .thenReturn(
                        java.util.stream.LongStream.rangeClosed(1, 100)
                                .mapToObj(
                                        id ->
                                                new RestaurantDisplay(
                                                        id,
                                                        "R" + id,
                                                        "r" + id,
                                                        "Address",
                                                        null,
                                                        null,
                                                        "image",
                                                        "OPEN",
                                                        List.of(
                                                                new RestaurantDisplay.Type(
                                                                        1L, "Type"))))
                                .toList());
        var result = service.getFavouritesByCustomerId(1L);
        assertThat(result).hasSize(100);
        assertThat(result.get(99).getRestaurant().getId()).isEqualTo(100L);
        assertThat(result.get(0).getCustomer().getName()).isEqualTo("Owner");
        verify(auth, times(1)).getUserDisplay(List.of(1L));
        verify(restaurants, times(1)).getRestaurantDisplay(anyList());
        verifyNoMoreInteractions(auth, restaurants);
    }

    @Test
    void anotherCustomerIsDeniedBeforeDatabaseOrRpcs() {
        assertThatThrownBy(() -> service.getFavouritesByCustomerId(2L))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        verifyNoInteractions(rows, auth, restaurants);
    }

    @Test
    void unpaginatedLargeHistoryIsRejectedBeforeEnrichment() {
        when(rows.findByCustomerId(eq(1L), any(Pageable.class))).thenReturn(data(101));
        assertThatThrownBy(() -> service.getFavouritesByCustomerId(1L))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        verifyNoInteractions(auth, restaurants);
    }

    @Test
    void missingDeletedTargetsRetainFavoriteIdentityAndEmptyResultDoesNotCallDependencies() {
        when(rows.findByCustomerId(eq(1L), any(Pageable.class))).thenReturn(data(1));
        when(auth.getUserDisplay(anyList())).thenReturn(List.of());
        when(restaurants.getRestaurantDisplay(anyList())).thenReturn(List.of());
        var result = service.getFavouritesByCustomerId(1L);
        assertThat(result.get(0).getId()).isEqualTo(1L);
        assertThat(result.get(0).getRestaurant()).isNull();
        clearInvocations(auth, restaurants);
        when(rows.findByCustomerId(eq(1L), any(Pageable.class))).thenReturn(List.of());
        assertThat(service.getFavouritesByCustomerId(1L)).isEmpty();
        verifyNoInteractions(auth, restaurants);
    }
}
