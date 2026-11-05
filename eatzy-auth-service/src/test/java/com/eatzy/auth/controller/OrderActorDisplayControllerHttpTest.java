package com.eatzy.auth.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.auth.repository.*;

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

@SpringJUnitConfig(OrderActorDisplayControllerHttpTest.Config.class)
class OrderActorDisplayControllerHttpTest {
    @Configuration
    @EnableMethodSecurity
    @Import(OrderActorDisplayController.class)
    static class Config {
        @Bean
        UserRepository first() {
            return mock(UserRepository.class);
        }

        @Bean
        DriverProfileRepository second() {
            return mock(DriverProfileRepository.class);
        }
    }

    @Autowired OrderActorDisplayController controller;
    @Autowired UserRepository first;
    @Autowired DriverProfileRepository second;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        reset(first, second);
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
                "INTERNAL_ORDER"
            })
    void onlyOrderServiceCanReadPrivateDisplay(String role) throws Exception {
        as(role);
        mvc.perform(
                        post("/api/v1/internal/auth/order-display")
                                .contentType("application/json")
                                .content("{\"userIds\": [], \"driverIds\": []}"))
                .andExpect(status().is(role.equals("INTERNAL_ORDER") ? 200 : 403));
        verifyNoInteractions(first, second);
    }

    @Test
    void invalidIdsAreRejectedBeforeQuerying() throws Exception {
        as("INTERNAL_ORDER");
        mvc.perform(
                        post("/api/v1/internal/auth/order-display")
                                .contentType("application/json")
                                .content("{\"userIds\": [-1], \"driverIds\": []}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(first, second);
    }
}
