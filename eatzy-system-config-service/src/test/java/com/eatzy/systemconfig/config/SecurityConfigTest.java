package com.eatzy.systemconfig.config;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

@SpringJUnitWebConfig(classes = {SecurityConfig.class, SecurityConfigTest.WebConfig.class})
@TestPropertySource(properties = "app.jwks.uri=http://localhost/unused-jwks")
class SecurityConfigTest {

    @Autowired private WebApplicationContext context;
    @Autowired private FilterChainProxy securityFilter;
    @MockitoBean private JwtDecoder jwtDecoder;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilter).build();
    }

    @ParameterizedTest
    @CsvSource({
        "POST,/api/v1/system-configurations",
        "PUT,/api/v1/system-configurations",
        "DELETE,/api/v1/system-configurations/1"
    })
    void anonymousCannotMutateSystemConfiguration(String method, String path) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), URI.create(path)))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @CsvSource({
        "/api/v1/system-configurations",
        "/api/v1/system-configurations/key/DELIVERY_FEE",
        "/actuator/health"
    })
    void configurationReadsAndHealthRemainPublic(String path) throws Exception {
        mvc.perform(request(HttpMethod.GET, URI.create(path))).andExpect(status().isOk());
    }

    @Test
    void authenticatedConfigurationUpdateReachesController() throws Exception {
        var guard =
                securityFilter.getFilterChains().get(0).getFilters().stream()
                        .filter(
                                f ->
                                        f
                                                instanceof
                                                com.eatzy.common.security
                                                        .CurrentAccountAuthenticationFilter)
                        .findFirst()
                        .orElseThrow();
        var client =
                (org.springframework.web.client.RestTemplate)
                        org.springframework.test.util.ReflectionTestUtils.getField(guard, "http");
        var auth = org.springframework.test.web.client.MockRestServiceServer.bindTo(client).build();
        auth.expect(
                        org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(
                                "http://localhost/api/v1/auth/account"))
                .andRespond(
                        org.springframework.test.web.client.response.MockRestResponseCreators
                                .withSuccess(
                                        "{\"data\":{\"user\":{\"id\":1,\"adminAreas\":[\"SETTINGS\"],\"role\":{\"name\":\"ADMIN\",\"active\":true}}}}",
                                        org.springframework.http.MediaType.APPLICATION_JSON));
        when(jwtDecoder.decode("valid-token"))
                .thenReturn(
                        Jwt.withTokenValue("valid-token")
                                .header("alg", "RS256")
                                .subject("admin@example.test")
                                .claim("user", java.util.Map.of("id", 1L))
                                .claim("permission", java.util.List.of("ROLE_ADMIN"))
                                .build());

        mvc.perform(
                        request(HttpMethod.PUT, URI.create("/api/v1/system-configurations"))
                                .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isOk());
        auth.verify();
    }

    @Test
    void customerCannotChangePricesOrCommissions() throws Exception {
        when(jwtDecoder.decode("customer-token"))
                .thenReturn(
                        Jwt.withTokenValue("customer-token")
                                .header("alg", "RS256")
                                .subject("customer@example.test")
                                .claim("permission", java.util.List.of("ROLE_CUSTOMER"))
                                .build());
        mvc.perform(
                        request(HttpMethod.PUT, URI.create("/api/v1/system-configurations"))
                                .header("Authorization", "Bearer customer-token"))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({
        "ADMIN,POST,200",
        "ADMIN,PUT,200",
        "ADMIN,DELETE,200",
        "CUSTOMER,POST,403",
        "CUSTOMER,PUT,403",
        "CUSTOMER,DELETE,403",
        "DRIVER,POST,403",
        "DRIVER,PUT,403",
        "DRIVER,DELETE,403",
        "RESTAURANT,POST,403",
        "RESTAURANT,PUT,403",
        "RESTAURANT,DELETE,403"
    })
    void everyMutationVerbRequiresAdministrator(String role, String method, int expected)
            throws Exception {
        String bearer = "matrix-" + role + "-" + method;
        when(jwtDecoder.decode(bearer))
                .thenReturn(
                        Jwt.withTokenValue(bearer)
                                .header("alg", "RS256")
                                .subject("matrix@invalid.test")
                                .claim("user", java.util.Map.of("id", 1L))
                                .claim("permission", java.util.List.of("ROLE_" + role))
                                .build());
        var guard =
                securityFilter.getFilterChains().get(0).getFilters().stream()
                        .filter(
                                f ->
                                        f
                                                instanceof
                                                com.eatzy.common.security
                                                        .CurrentAccountAuthenticationFilter)
                        .findFirst()
                        .orElseThrow();
        var client =
                (org.springframework.web.client.RestTemplate)
                        org.springframework.test.util.ReflectionTestUtils.getField(guard, "http");
        var auth = org.springframework.test.web.client.MockRestServiceServer.bindTo(client).build();
        if (expected == 200)
            auth.expect(
                            org.springframework.test.web.client.match.MockRestRequestMatchers
                                    .requestTo("http://localhost/api/v1/auth/account"))
                    .andRespond(
                            org.springframework.test.web.client.response.MockRestResponseCreators
                                    .withSuccess(
                                            "{\"data\":{\"user\":{\"id\":1,\"adminAreas\":[\"SETTINGS\"],\"role\":{\"name\":\"ADMIN\",\"active\":true}}}}",
                                            org.springframework.http.MediaType.APPLICATION_JSON));
        String path = "/api/v1/system-configurations" + (method.equals("DELETE") ? "/1" : "");
        mvc.perform(
                        request(HttpMethod.valueOf(method), URI.create(path))
                                .header("Authorization", "Bearer " + bearer))
                .andExpect(status().is(expected));
        auth.verify();
    }

    @Test
    void onlyAnAdministratorOfTheSettingsChangesThem() throws Exception {
        for (var method : com.eatzy.systemconfig.controller.SystemConfigurationController.class.getDeclaredMethods()) {
            boolean isWrite =
                    method.isAnnotationPresent(org.springframework.web.bind.annotation.PostMapping.class)
                            || method.isAnnotationPresent(org.springframework.web.bind.annotation.PutMapping.class)
                            || method.isAnnotationPresent(org.springframework.web.bind.annotation.DeleteMapping.class);
            var rule = method.getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class);
            org.assertj.core.api.Assertions.assertThat(rule == null ? null : rule.value())
                    .as(method.getName())
                    .isEqualTo(isWrite ? "hasAuthority('AREA_SETTINGS')" : null);
        }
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
        @RequestMapping({
            "/api/v1/system-configurations",
            "/api/v1/system-configurations/1",
            "/api/v1/system-configurations/key/DELIVERY_FEE",
            "/actuator/health"
        })
        String configuration() {
            return "ok";
        }
    }
}
