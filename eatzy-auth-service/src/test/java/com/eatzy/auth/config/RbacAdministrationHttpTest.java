package com.eatzy.auth.config;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.auth.controller.*;
import com.eatzy.auth.domain.Permission;
import com.eatzy.auth.domain.Role;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.auth.service.*;
import com.nimbusds.jose.jwk.RSAKey;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.*;

import java.util.*;
import java.util.stream.Stream;

@SpringJUnitWebConfig({SecurityConfiguration.class, RbacAdministrationHttpTest.Web.class})
@TestPropertySource(
        properties = {
            "foodDelivery.jwt.keystore-path=classpath:unused-test-key",
            "foodDelivery.jwt.keystore-password=unused-test-password",
            "foodDelivery.jwt.key-alias=unused-test-alias",
            "EATZY_ORDER_SERVICE_TOKEN=synthetic-order-service-token-1234567890"
        })
class RbacAdministrationHttpTest {
    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    @Import({
        RoleController.class,
        PermissionController.class,
        CustomAuthenticationEntryPoint.class,
        com.eatzy.common.exception.GlobalException.class
    })
    static class Web implements WebMvcConfigurer {
        @Bean
        com.fasterxml.jackson.databind.ObjectMapper objectMapper() {
            return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        }

        @Override
        public void configureMessageConverters(
                List<org.springframework.http.converter.HttpMessageConverter<?>> converters) {
            converters.add(
                    new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter(
                            new com.fasterxml.jackson.databind.ObjectMapper()
                                    .findAndRegisterModules()));
        }

        @Override
        public void addArgumentResolvers(
                List<org.springframework.web.method.support.HandlerMethodArgumentResolver>
                        resolvers) {
            resolvers.add(new org.springframework.data.web.PageableHandlerMethodArgumentResolver());
            resolvers.add(
                    new org.springframework.web.method.support.HandlerMethodArgumentResolver() {
                        public boolean supportsParameter(
                                org.springframework.core.MethodParameter p) {
                            return org.springframework.data.jpa.domain.Specification.class
                                    .isAssignableFrom(p.getParameterType());
                        }

                        public Object resolveArgument(
                                org.springframework.core.MethodParameter p,
                                org.springframework.web.method.support.ModelAndViewContainer m,
                                org.springframework.web.context.request.NativeWebRequest r,
                                org.springframework.web.bind.support.WebDataBinderFactory b) {
                            return null;
                        }
                    });
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy filters;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean JwtEncoder encoder;
    @MockitoBean RSAKey key;
    @MockitoBean UserRepository users;
    @MockitoBean AuthAdmissionService admission;
    @MockitoBean RoleService roles;
    @MockitoBean PermissionService permissions;
    MockMvc mvc;

    record Route(String method, String path) {}

    static Stream<org.junit.jupiter.params.provider.Arguments> matrix() {
        var routes =
                List.of(
                        new Route("GET", "/roles"),
                        new Route("GET", "/roles/1"),
                        new Route("POST", "/roles"),
                        new Route("PUT", "/roles"),
                        new Route("DELETE", "/roles/1"),
                        new Route("GET", "/permissions"),
                        new Route("POST", "/permissions"),
                        new Route("PUT", "/permissions"),
                        new Route("DELETE", "/permissions/1"));
        return Stream.of("ANONYMOUS", "CUSTOMER", "DRIVER", "RESTAURANT", "ADMIN", "SERVICE")
                .flatMap(
                        actor ->
                                routes.stream()
                                        .map(
                                                route ->
                                                        org.junit.jupiter.params.provider.Arguments
                                                                .of(actor, route)));
    }

    @BeforeEach
    void setup() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(filters).build();
        var role = new Role();
        role.setId(1L);
        role.setName("Synthetic");
        role.setActive(true);
        when(roles.getRoleById(1L)).thenReturn(role);
        when(roles.createRole(any())).thenReturn(role);
        when(roles.updateRole(any())).thenReturn(role);
        var p = new Permission("Synthetic", "/synthetic", "GET", "SYNTHETIC");
        p.setId(1L);
        when(permissions.getPermissionById(1L)).thenReturn(p);
        when(permissions.createPermission(any())).thenReturn(p);
        when(permissions.updatePermission(any())).thenReturn(p);
    }

    @ParameterizedTest
    @MethodSource("matrix")
    void adminOnlyRoutesRejectAnonymousOrdinaryRolesAndServiceCredentials(String actor, Route route)
            throws Exception {
        var request =
                request(
                                org.springframework.http.HttpMethod.valueOf(route.method()),
                                "/api/v1" + route.path())
                        .contentType("application/json")
                        .content(
                                route.path().startsWith("/roles")
                                        ? "{\"name\":\"Synthetic\",\"active\":true}"
                                        : "{\"name\":\"Synthetic\",\"apiPath\":\"/synthetic\",\"method\":\"GET\",\"module\":\"SYNTHETIC\"}");
        if (actor.equals("SERVICE"))
            request.header("X-Eatzy-Service", "eatzy-order-service")
                    .header("X-Eatzy-Service-Token", "synthetic-order-service-token-1234567890");
        else if (!actor.equals("ANONYMOUS")) {
            var role = new Role();
            role.setName(actor);
            role.setActive(true);
            var user =
                    User.builder()
                            .id(1L)
                            .email("synthetic@example.test")
                            .sessionId("synthetic-session")
                            .role(role)
                            .isActive(true)
                            .build();
            when(users.accountState(user.getEmail()))
                    .thenReturn(
                            Optional.of(
                                    new com.eatzy.auth.domain.res.auth.AccountState(
                                            user.getId(),
                                            user.getEmail(),
                                            user.getName(),
                                            user.getIsActive(),
                                            user.isAccountBlocked(),
                                            user.getSessionId(),
                                            role.getId(),
                                            role.getName(),
                                            role.isActive(),
                                            actor.equals("ADMIN") ? "ALL" : null)));
            when(decoder.decode("synthetic-access"))
                    .thenReturn(
                            Jwt.withTokenValue("synthetic")
                                    .header("alg", "none")
                                    .subject(user.getEmail())
                                    .claim("token_use", "access")
                                    .claim("session_id", "synthetic-session")
                                    .claim("user", Map.of("id", 1L))
                                    .claim("permission", List.of("ROLE_" + actor))
                                    .build());
            request.header("Authorization", "Bearer synthetic-access");
        }
        var result =
                mvc.perform(request)
                        .andExpect(
                                status().is(
                                                actor.equals("ADMIN")
                                                        ? 200
                                                        : actor.equals("ANONYMOUS") ? 401 : 403));
        if (!actor.equals("ADMIN")) {
            result.andExpect(jsonPath("$.statusCode").value(actor.equals("ANONYMOUS") ? 401 : 403));
            verifyNoInteractions(roles, permissions);
        }
    }
}
