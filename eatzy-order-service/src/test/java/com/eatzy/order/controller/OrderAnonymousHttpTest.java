package com.eatzy.order.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.order.config.SecurityConfiguration;
import com.eatzy.order.dto.response.ResDeliveryFeeDTO;
import com.eatzy.order.service.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.*;

import java.util.List;

/** Real production resource filter chain, with mocked crypto and no remote account calls. */
@SpringJUnitWebConfig({
    SecurityConfiguration.class,
    OrderAuthorizationHttpTest.Config.class,
    OrderAnonymousHttpTest.Web.class
})
@TestPropertySource(properties = "app.jwks.uri=http://127.0.0.1:1/unused-jwks")
class OrderAnonymousHttpTest {
    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    @Import({
        com.eatzy.common.exception.GlobalException.class,
        com.eatzy.common.config.FormatRestResponse.class
    })
    static class Web implements WebMvcConfigurer {
        @Override
        public void configureMessageConverters(
                List<org.springframework.http.converter.HttpMessageConverter<?>> converters) {
            converters.add(
                    new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter(
                            new com.fasterxml.jackson.databind.ObjectMapper()
                                    .findAndRegisterModules()
                                    .disable(
                                            com.fasterxml.jackson.databind.SerializationFeature
                                                    .WRITE_DATES_AS_TIMESTAMPS)));
        }

        @Override
        public void addArgumentResolvers(
                List<org.springframework.web.method.support.HandlerMethodArgumentResolver>
                        resolvers) {
            resolvers.add(new org.springframework.data.web.PageableHandlerMethodArgumentResolver());
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy chain;

    @MockitoBean(name = "orderService")
    OrderService orders;

    @Autowired OrderEarningsSummaryService earnings;
    @MockitoBean JwtDecoder decoder;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        reset(orders, earnings);
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(chain).build();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/orders/10",
                "/orders",
                "/orders/customer/1",
                "/orders/driver/2",
                "/orders/restaurant/20",
                "/orders/driver/2/active",
                "/orders/my-customer",
                "/orders/my-driver",
                "/orders/my-restaurant",
                "/orders/internal/10",
                "/internal/orders/10",
                "/internal/orders/driver/2/location-target",
                "/earnings/order/10",
                "/earnings/driver/2/total",
                "/earnings/restaurant/20/total"
            })
    void anonymousReadsNeverReachBusinessLogic(String path) throws Exception {
        mvc.perform(get("/api/v1" + path)).andExpect(status().isUnauthorized());
        verifyNoInteractions(orders, earnings, decoder);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "restaurant/accept",
                "restaurant/reject",
                "restaurant/ready",
                "assign-driver",
                "customer/cancel",
                "driver/accept",
                "driver/reject",
                "driver/picked-up",
                "driver/arrived",
                "driver/delivered"
            })
    void anonymousLifecycleCommandsNeverReachBusinessLogic(String command) throws Exception {
        mvc.perform(patch("/api/v1/orders/10/" + command)).andExpect(status().isUnauthorized());
        verifyNoInteractions(orders, earnings, decoder);
    }

    @Test
    void onlyDeliveryFeeIsPublicAndCreationStillRequiresAuthentication() throws Exception {
        when(orders.getDeliveryFee(anyLong(), any(), any())).thenReturn(new ResDeliveryFeeDTO());
        mvc.perform(
                        post("/api/v1/orders/delivery-fee")
                                .contentType("application/json")
                                .content(
                                        "{\"restaurantId\":20,\"deliveryLatitude\":10,\"deliveryLongitude\":106}"))
                .andExpect(status().isOk());
        clearInvocations(orders);
        mvc.perform(post("/api/v1/orders").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(orders, earnings, decoder);
    }
}
