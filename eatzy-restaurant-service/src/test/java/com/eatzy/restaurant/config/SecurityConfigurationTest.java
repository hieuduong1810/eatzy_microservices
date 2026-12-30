package com.eatzy.restaurant.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.net.URI;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitWebConfig(classes = {SecurityConfiguration.class, SecurityConfigurationTest.WebConfig.class})
@TestPropertySource(properties = "app.jwks.uri=http://localhost/unused-jwks")
class SecurityConfigurationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private FilterChainProxy securityFilter;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private com.eatzy.restaurant.repository.RestaurantStaffRepository staff;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilter).build();
    }

    @ParameterizedTest
    @CsvSource({
            "POST,/api/v1/restaurants",
            "PUT,/api/v1/restaurants",
            "DELETE,/api/v1/restaurants/1",
            "POST,/api/v1/restaurants/1/approve",
            "POST,/api/v1/dishes",
            "DELETE,/api/v1/dishes/1",
            "PUT,/api/v1/menu-options"
    })
    void anonymousCannotMutatePublicCatalog(String method, String path) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), URI.create(path)))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @CsvSource({"/api/v1/restaurants", "/api/v1/dishes/1", "/api/v1/menu-options/1"})
    void catalogReadsRemainPublic(String path) throws Exception {
        mvc.perform(request(HttpMethod.GET, URI.create(path)))
                .andExpect(status().isOk());
    }

    @Test
    void authenticatedMutationStillReachesController() throws Exception {
        var guard=securityFilter.getFilterChains().get(0).getFilters().stream().filter(f->f instanceof com.eatzy.common.security.CurrentAccountAuthenticationFilter).findFirst().orElseThrow();
        var client=(org.springframework.web.client.RestTemplate)org.springframework.test.util.ReflectionTestUtils.getField(guard,"http");
        var auth=org.springframework.test.web.client.MockRestServiceServer.bindTo(client).build();
        auth.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo("http://localhost/api/v1/auth/account"))
            .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess("{\"data\":{\"user\":{\"id\":1,\"role\":{\"name\":\"RESTAURANT\",\"active\":true}}}}",org.springframework.http.MediaType.APPLICATION_JSON));
        when(jwtDecoder.decode("valid-token")).thenReturn(Jwt.withTokenValue("valid-token")
                .header("alg", "RS256").subject("owner@example.test").claim("user",java.util.Map.of("id",1L)).claim("permission",java.util.List.of("ROLE_RESTAURANT")).build());

        mvc.perform(request(HttpMethod.PUT, URI.create("/api/v1/restaurants"))
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isOk());
        auth.verify();
    }

    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    static class WebConfig {
        @Bean
        TestEndpoints testEndpoints() {
            return new TestEndpoints();
        }
    }

    @RestController
    static class TestEndpoints {
        @RequestMapping({"/api/v1/restaurants", "/api/v1/restaurants/1", "/api/v1/restaurants/1/approve",
                "/api/v1/dishes", "/api/v1/dishes/1", "/api/v1/menu-options", "/api/v1/menu-options/1"})
        String catalog() {
            return "ok";
        }
    }
}
