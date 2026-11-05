package com.eatzy.interaction.config;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.*;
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
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@SpringJUnitWebConfig({SecurityConfiguration.class, ReviewRouteSecurityTest.Web.class})
@TestPropertySource(properties = "app.jwks.uri=http://localhost/unused-test-key")
class ReviewRouteSecurityTest {
    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    @Import(Endpoint.class)
    static class Web {}

    @RestController
    static class Endpoint {
        @GetMapping("/api/v1/reviews/**")
        String get() {
            return "ok";
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy chain;
    @MockitoBean JwtDecoder jwtDecoder;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(chain).build();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/customer/1",
                "/customer/1/paginated",
                "/order/1",
                "/order/1/paginated",
                "/my-restaurant"
            })
    void privateReviewReadsRequireAuthentication(String path) throws Exception {
        mvc.perform(get("/api/v1/reviews" + path)).andExpect(status().isUnauthorized());
        verifyNoInteractions(jwtDecoder);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/target", "/target/paginated", "/target-id"})
    void publicReviewTargetsRemainReadable(String path) throws Exception {
        mvc.perform(get("/api/v1/reviews" + path)).andExpect(status().isOk());
        verifyNoInteractions(jwtDecoder);
    }
}
