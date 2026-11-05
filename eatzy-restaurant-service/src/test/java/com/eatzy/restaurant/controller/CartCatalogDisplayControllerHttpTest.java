package com.eatzy.restaurant.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.restaurant.repository.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

@SpringJUnitConfig(CartCatalogDisplayControllerHttpTest.Config.class)
class CartCatalogDisplayControllerHttpTest {
    @Configuration
    @EnableMethodSecurity
    @Import(CartCatalogDisplayController.class)
    static class Config {
        @Bean
        RestaurantRepository first() {
            return mock(RestaurantRepository.class);
        }

        @Bean
        DishRepository second() {
            return mock(DishRepository.class);
        }

        @Bean
        MenuOptionRepository third() {
            return mock(MenuOptionRepository.class);
        }
    }

    @Autowired CartCatalogDisplayController controller;
    @Autowired RestaurantRepository first;
    @Autowired DishRepository second;
    @Autowired MenuOptionRepository third;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        reset(first, second, third);
        mvc =
                MockMvcBuilders.standaloneSetup(controller)
                        .setControllerAdvice(new com.eatzy.common.exception.GlobalException())
                        .build();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    void as(String role) {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                "synthetic-service",
                                "unused",
                                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "CUSTOMER",
                "DRIVER",
                "RESTAURANT",
                "ADMIN",
                "INTERNAL_PAYMENT",
                "INTERNAL_COMMUNICATION",
                "INTERNAL_AUTH",
                "INTERNAL_RESTAURANT",
                "INTERNAL_ORDER",
                "INTERNAL_CART"
            })
    void onlyCartServiceCanReadPrivateDisplay(String role) throws Exception {
        as(role);
        mvc.perform(
                        post("/api/v1/internal/restaurants/cart-display")
                                .contentType("application/json")
                                .content("{\"restaurantIds\": [], \"dishIds\": []}"))
                .andExpect(status().is(role.equals("INTERNAL_CART") ? 200 : 403));
        verifyNoInteractions(first, second, third);
    }

    @Test
    void invalidIdsAreRejectedBeforeQuerying() throws Exception {
        as("INTERNAL_CART");
        mvc.perform(
                        post("/api/v1/internal/restaurants/cart-display")
                                .contentType("application/json")
                                .content("{\"restaurantIds\": [-1], \"dishIds\": []}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(first, second, third);
    }
}
