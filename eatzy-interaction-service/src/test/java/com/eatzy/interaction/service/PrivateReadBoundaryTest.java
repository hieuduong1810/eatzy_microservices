package com.eatzy.interaction.service;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.interaction.controller.*;
import com.eatzy.interaction.designpattern.adapter.*;
import com.eatzy.interaction.domain.Favorite;
import com.eatzy.interaction.repository.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.*;

/**
 * Exercises actual HTTP controllers/service ownership checks; JWT signature verification is covered
 * separately.
 */
@SpringJUnitWebConfig(PrivateReadBoundaryTest.Config.class)
class PrivateReadBoundaryTest {
    @Autowired WebApplicationContext context;
    @Autowired UserRestaurantScoreRepository scores;
    @Autowired UserTypeScoreRepository types;
    @Autowired FavoriteRepository favorites;
    @Autowired AuthServiceClient auth;
    @Autowired RestaurantServiceClient restaurants;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        reset(scores, types, favorites, auth, restaurants);
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    void login(String role) {
        var jwt =
                Jwt.withTokenValue("test")
                        .header("alg", "RS256")
                        .claim("user", Map.of("id", 1L))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt, authorities(role)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CUSTOMER", "DRIVER", "RESTAURANT"})
    void rolesCannotReadAnotherUsersScores(String role) throws Exception {
        login(role);
        mvc.perform(
                        post("/api/v1/interaction/batch-scores")
                                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                                .content("{\"userId\":2,\"restaurantIds\":[10],\"typeIds\":[20]}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(scores, types);
    }

    @Test
    void aFavoriteAddsTenPointsAndOldPointsHaveFaded() throws Exception {
        login("CUSTOMER");
        var lastMonth = java.time.Instant.now().atZone(java.time.ZoneOffset.UTC).withDayOfMonth(15).minusMonths(1).toInstant();
        when(scores.findByUserIdAndRestaurantIdIn(1L, List.of(10L, 11L)))
                .thenReturn(List.of(new com.eatzy.interaction.domain.UserRestaurantScore(1L, 1L, 10L, 20, lastMonth)));
        when(favorites.findByCustomerIdAndRestaurantIdIn(1L, List.of(10L, 11L)))
                .thenReturn(List.of(new Favorite(1L, 1L, 10L), new Favorite(2L, 1L, 11L)));
        mvc.perform(
                        post("/api/v1/interaction/batch-scores")
                                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                                .content("{\"userId\":1,\"restaurantIds\":[10,11]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.restaurantScores[0].score").value(26))
                .andExpect(jsonPath("$.restaurantScores[1].score").value(10));
    }

    @Test
    void ownScoreLookupCannotExpandRestaurantOrUserScope() throws Exception {
        login("CUSTOMER");
        when(scores.findByUserIdAndRestaurantIdIn(1L, List.of(10L))).thenReturn(List.of());
        mvc.perform(
                        post("/api/v1/interaction/batch-scores")
                                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                                .content("{\"userId\":1,\"restaurantIds\":[10]}"))
                .andExpect(status().isOk());
        verify(scores).findByUserIdAndRestaurantIdIn(1L, List.of(10L));
        verifyNoMoreInteractions(scores);
        verifyNoInteractions(types);
    }

    @Test
    void administratorMayInspectAnExplicitOtherUser() throws Exception {
        login("ADMIN");
        when(scores.findByUserIdAndRestaurantIdIn(2L, List.of(10L))).thenReturn(List.of());
        mvc.perform(
                        post("/api/v1/interaction/batch-scores")
                                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                                .content("{\"userId\":2,\"restaurantIds\":[10]}"))
                .andExpect(status().isOk());
        verify(scores).findByUserIdAndRestaurantIdIn(2L, List.of(10L));
    }

    @Test
    void oversizedScoreRequestIsRejectedBeforeDatabase() throws Exception {
        login("CUSTOMER");
        String ids = String.join(",", Collections.nCopies(501, "10"));
        mvc.perform(
                        post("/api/v1/interaction/batch-scores")
                                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                                .content("{\"userId\":1,\"restaurantIds\":[" + ids + "]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(scores, types);
    }

    @Test
    void favoriteIdentityCannotExposeAnotherCustomersNameOrRestaurant() throws Exception {
        login("CUSTOMER");
        var favorite = new Favorite();
        favorite.setId(2L);
        favorite.setCustomerId(2L);
        favorite.setRestaurantId(20L);
        when(favorites.findById(2L)).thenReturn(Optional.of(favorite));
        mvc.perform(get("/api/v1/favorites/2")).andExpect(status().isForbidden());
        verifyNoInteractions(auth, restaurants);
    }

    @Configuration
    @EnableWebMvc
    @Import({
        UserScoringController.class,
        FavoriteController.class,
        FavoriteService.class,
        UserScoringService.class,
        com.eatzy.common.exception.GlobalException.class
    })
    static class Config {
        @Bean
        UserRestaurantScoreRepository scores() {
            return mock(UserRestaurantScoreRepository.class);
        }

        @Bean
        UserTypeScoreRepository types() {
            return mock(UserTypeScoreRepository.class);
        }

        @Bean
        FavoriteRepository favorites() {
            return mock(FavoriteRepository.class);
        }

        @Bean
        AuthServiceClient auth() {
            return mock(AuthServiceClient.class);
        }

        @Bean
        RestaurantServiceClient restaurants() {
            return mock(RestaurantServiceClient.class);
        }
    }

    /** A main administrator has every area. */
    private static List<SimpleGrantedAuthority> authorities(String role) {
        var names = new java.util.ArrayList<>(List.of("ROLE_" + role));
        if (role.equals("ADMIN"))
            for (var area : com.eatzy.common.security.AdminArea.values()) names.add(area.authority());
        return names.stream().map(SimpleGrantedAuthority::new).toList();
    }
}
