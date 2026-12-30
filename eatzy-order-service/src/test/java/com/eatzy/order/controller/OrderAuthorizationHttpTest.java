package com.eatzy.order.controller;

import com.eatzy.common.dto.StoreAccess;
import com.eatzy.common.security.StoreRole;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.common.exception.GlobalException;
import com.eatzy.order.config.OrderAccess;
import com.eatzy.order.designpattern.adapter.*;
import com.eatzy.order.domain.*;
import com.eatzy.order.dto.response.*;
import com.eatzy.order.repository.*;
import com.eatzy.order.service.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.core.MethodParameter;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.*;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.*;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

/** Actual MVC mappings and method-security guards; business state/JPA are a separate suite. */
@SpringJUnitConfig(OrderAuthorizationHttpTest.Config.class)
class OrderAuthorizationHttpTest {
    @Configuration
    @EnableMethodSecurity
    @Import({
        OrderController.class,
        OrderEarningsSummaryController.class,
        DriverLocationTargetController.class,
        MenuSalesController.class,
        OrderAccess.class
    })
    static class Config {
        @Bean
        OrderEarningsSummaryService earnings() {
            return mock(OrderEarningsSummaryService.class);
        }

        @Bean
        OrderRepository orders() {
            return mock(OrderRepository.class);
        }

        @Bean
        RestaurantServiceClient restaurants() {
            return mock(RestaurantServiceClient.class);
        }

        @Bean
        AuthServiceClient auth() {
            return mock(AuthServiceClient.class);
        }

        @Bean
        OrderItemRepository items() {
            return mock(OrderItemRepository.class);
        }
    }

    @Autowired OrderController controller;
    @Autowired OrderEarningsSummaryController earningController;
    @Autowired DriverLocationTargetController location;
    @Autowired MenuSalesController sales;

    @org.springframework.test.context.bean.override.mockito.MockitoBean(name = "orderService")
    OrderService service;

    @Autowired OrderEarningsSummaryService earnings;
    @Autowired OrderRepository orders;
    @Autowired RestaurantServiceClient restaurants;
    @Autowired AuthServiceClient auth;
    @Autowired OrderItemRepository items;
    MockMvc mvc;

    record Actor(String role, long id) {}

    record Route(String verb, String path, String policy) {}

    static List<Actor> actors() {
        return List.of(
                new Actor("CUSTOMER", 1),
                new Actor("CUSTOMER", 2),
                new Actor("CUSTOMER", 99),
                new Actor("DRIVER", 2),
                new Actor("DRIVER", 1),
                new Actor("DRIVER", 99),
                new Actor("RESTAURANT", 3),
                new Actor("RESTAURANT", 99),
                new Actor("ADMIN", 9),
                new Actor("INTERNAL_PAYMENT", 99),
                new Actor("INTERNAL_COMMUNICATION", 99),
                new Actor("INTERNAL_RESTAURANT", 99),
                new Actor("INTERNAL_INTERACTION", 99),
                new Actor("INTERNAL_AUTH", 99),
                new Actor("INTERNAL_ORDER", 99));
    }

    static List<Route> routes() {
        var r = new ArrayList<Route>();
        r.add(new Route("POST", "/orders", "CREATE"));
        r.add(new Route("POST", "/orders/delivery-fee", "FEE"));
        r.add(new Route("GET", "/orders/10", "READ"));
        r.add(new Route("GET", "/orders", "ADMIN"));
        r.add(new Route("PUT", "/orders", "NEVER"));
        r.add(new Route("DELETE", "/orders/10", "NEVER"));
        for (String path :
                List.of(
                        "/orders/restaurant/20",
                        "/orders/restaurant/20/status/READY",
                        "/orders/restaurant/20/date-range",
                        "/orders/restaurant/20/report-page?startDate=2026-12-01T00:00:00Z&endDate=2026-12-02T00:00:00Z",
                        "/earnings/restaurant/20/total")) r.add(new Route("GET", path, "OWNER"));
        r.add(new Route("GET", "/orders/customer/1", "SELF_CUSTOMER"));
        for (String path :
                List.of("/orders/driver/2", "/orders/driver/2/active", "/earnings/driver/2/total"))
            r.add(new Route("GET", path, "SELF_DRIVER"));
        r.add(new Route("GET", "/orders/my-customer", "MY_CUSTOMER"));
        r.add(new Route("GET", "/orders/my-driver", "MY_DRIVER"));
        r.add(new Route("GET", "/orders/my-restaurant", "MY_OWNER"));
        r.add(new Route("GET", "/orders/my-restaurant/status/READY", "MY_OWNER"));
        for (String step :
                List.of(
                        "restaurant/accept",
                        "restaurant/reject",
                        "restaurant/ready",
                        "assign-driver")) r.add(new Route("PATCH", "/orders/10/" + step, "OWNER"));
        r.add(new Route("PATCH", "/orders/10/customer/cancel", "CUSTOMER"));
        for (String step : List.of("accept", "reject", "picked-up", "arrived", "delivered"))
            r.add(new Route("PATCH", "/orders/10/driver/" + step, "DRIVER"));
        r.add(new Route("GET", "/earnings/order/10", "READ"));
        for (String path : List.of("/orders/internal/10", "/internal/orders/10"))
            r.add(new Route("GET", path, "INTERNAL_READ"));
        for (String path :
                List.of(
                        "/orders/internal/driver/2/active",
                        "/internal/orders/driver/2/active",
                        "/internal/orders/driver/2/location-target"))
            r.add(new Route("GET", path, "INTERNAL_COMMUNICATION"));
        r.add(new Route("GET", "/internal/orders/restaurant/20/dish-sales", "INTERNAL_RESTAURANT"));
        return r;
    }

    static Stream<Arguments> matrix() {
        return actors().stream().flatMap(a -> routes().stream().map(r -> Arguments.of(a, r)));
    }

    static boolean allowed(Actor a, String policy) {
        boolean admin = a.role.equals("ADMIN"), owner = a.role.equals("RESTAURANT") && a.id == 3;
        return switch (policy) {
            case "FEE" -> true;
            case "NEVER" -> false;
            case "ADMIN" -> admin;
            case "CREATE" -> a.role.equals("CUSTOMER");
            case "READ" -> admin || a.id == 1 || a.id == 2 || owner;
            case "OWNER" -> admin || owner;
            case "CUSTOMER" -> admin || a.role.equals("CUSTOMER") && a.id == 1;
            case "DRIVER" -> a.role.equals("DRIVER") && a.id == 2;
            case "SELF_CUSTOMER" -> admin || a.id == 1;
            case "SELF_DRIVER" -> admin || a.id == 2;
            case "MY_CUSTOMER" -> admin || a.role.equals("CUSTOMER");
            case "MY_DRIVER" -> admin || a.role.equals("DRIVER");
            case "MY_OWNER" -> admin || a.role.equals("RESTAURANT");
            case "INTERNAL_READ" -> Set.of(
                            "INTERNAL_PAYMENT",
                            "INTERNAL_COMMUNICATION",
                            "INTERNAL_RESTAURANT",
                            "INTERNAL_INTERACTION")
                    .contains(a.role);
            default -> a.role.equals(policy);
        };
    }

    @BeforeEach
    void setup() throws Exception {
        reset(service, earnings, orders, restaurants, auth, items);
        var scope = mock(OrderRepository.AccessScope.class);
        when(scope.getCustomerId()).thenReturn(1L);
        when(scope.getDriverId()).thenReturn(2L);
        when(scope.getRestaurantId()).thenReturn(20L);
        when(orders.accessScope(10L)).thenReturn(Optional.of(scope));
        when(restaurants.getRestaurantById(20L)).thenReturn(Map.of("ownerId", 3L));
        var dto = new ResOrderDTO();
        dto.setId(10L);
        dto.setWorkflowStatus("ACTIVE");
        dto.setTotalAmount(new BigDecimal("110.00"));
        dto.setCreatedAt(Instant.parse("2026-11-01T00:00:00Z"));
        when(service.getOrderDTOById(anyLong())).thenReturn(dto);
        when(service.getActiveOrderDTOByDriverId(anyLong())).thenReturn(dto);
        when(service.createOrderFromReqDTO(any(), anyString(), anyString(), anyString()))
                .thenReturn(dto);
        when(earnings.getDriverTotalEarnings(anyLong())).thenReturn(BigDecimal.ZERO);
        when(earnings.getRestaurantTotalEarnings(anyLong())).thenReturn(BigDecimal.ZERO);
        when(earnings.getByOrderId(10L))
                .thenReturn(
                        Optional.of(
                                OrderEarningsSummary.builder()
                                        .id(7L)
                                        .order(Order.builder().id(10L).build())
                                        .orderSubtotal(new BigDecimal("100.00"))
                                        .build()));
        mvc =
                MockMvcBuilders.standaloneSetup(controller, earningController, location, sales)
                        .setControllerAdvice(
                                new GlobalException(),
                                new com.eatzy.common.config.FormatRestResponse())
                        .setMessageConverters(
                                new org.springframework.http.converter.json
                                        .MappingJackson2HttpMessageConverter(
                                        new com.fasterxml.jackson.databind.ObjectMapper()
                                                .findAndRegisterModules()
                                                .disable(
                                                        com.fasterxml.jackson.databind
                                                                .SerializationFeature
                                                                .WRITE_DATES_AS_TIMESTAMPS)))
                        .setCustomArgumentResolvers(
                                new PageableHandlerMethodArgumentResolver(),
                                new HandlerMethodArgumentResolver() {
                                    public boolean supportsParameter(MethodParameter p) {
                                        return Specification.class.isAssignableFrom(
                                                p.getParameterType());
                                    }

                                    public Object resolveArgument(
                                            MethodParameter p,
                                            ModelAndViewContainer c,
                                            NativeWebRequest r,
                                            WebDataBinderFactory f) {
                                        return null;
                                    }
                                })
                        .build();
    }

    void as(Actor actor) {
        var jwt =
                Jwt.withTokenValue("fixture")
                        .header("alg", "none")
                        .subject("actor@example.test")
                        .claim("user", Map.of("id", actor.id))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt, authorities(actor.role)));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @MethodSource("matrix")
    void everyOrderAndEarningsRouteChecksActorAndScope(Actor actor, Route route) throws Exception {
        as(actor);
        boolean permitted = allowed(actor, route.policy);
        String body =
                route.policy.equals("FEE")
                        ? "{\"restaurantId\":20,\"deliveryLatitude\":10,\"deliveryLongitude\":106}"
                        : route.policy.equals("CREATE")
                                ? "{\"customer\":{\"id\":"
                                        + actor.id
                                        + "},\"restaurant\":{\"id\":20},\"deliveryAddress\":\"Synthetic\",\"deliveryLatitude\":10,\"deliveryLongitude\":106,\"deliveryFee\":10,\"orderItems\":[{\"dish\":{\"id\":1},\"quantity\":1}]}"
                                : "{}";
        mvc.perform(
                        request(HttpMethod.valueOf(route.verb), URI.create("/api/v1" + route.path))
                                .header("Idempotency-Key", "http-fixture-request-0001")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(
                        status().is(permitted ? (route.policy.equals("CREATE") ? 201 : 200) : 403));
        if (!permitted) verifyNoInteractions(service, earnings);
        verify(orders, never())
                .findById(anyLong()); // Authorization reads scalar scope, not cached entities.
    }

    @ParameterizedTest
    @ValueSource(strings={"{\"restaurantId\":0,\"deliveryLatitude\":10,\"deliveryLongitude\":106}","{\"restaurantId\":20,\"deliveryLatitude\":91,\"deliveryLongitude\":106}","{\"restaurantId\":20,\"deliveryLatitude\":10,\"deliveryLongitude\":181}","{\"restaurantId\":20,\"deliveryLatitude\":\"NaN\",\"deliveryLongitude\":106}","{\"restaurantId\":20,\"deliveryLatitude\":\"Infinity\",\"deliveryLongitude\":106}"})
    void invalidQuoteIsRejectedBeforePricingCalls(String body)throws Exception {
        mvc.perform(post("/api/v1/orders/delivery-fee").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void activeOrderNoContentAndEarningsJsonKeepTheirWireShapes() throws Exception {
        as(new Actor("DRIVER", 2));
        when(service.getActiveOrderDTOByDriverId(2L)).thenReturn(null);
        mvc.perform(get("/api/v1/orders/driver/2/active")).andExpect(status().isNoContent());
        as(new Actor("CUSTOMER", 1));
        String body =
                mvc.perform(get("/api/v1/earnings/order/10"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.orderId").value(10))
                        .andExpect(jsonPath("$.data.orderSubtotal").value(100))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(body).doesNotContain("orderItems", "hibernateLazyInitializer", "\"order\":");
        mvc.perform(get("/api/v1/orders/10"))
                .andExpect(jsonPath("$.data.createdAt").value("2026-11-01T00:00:00Z"))
                .andExpect(jsonPath("$.data.totalAmount").value(110));
    }

    @Test
    void missingIdempotencyHeaderOrInvalidBodyCannotReachOrderCreation() throws Exception {
        as(new Actor("CUSTOMER", 1));
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    /** A main administrator has every area. */
    private static List<SimpleGrantedAuthority> authorities(String role) {
        var names = new java.util.ArrayList<>(List.of("ROLE_" + role));
        if (role.equals("ADMIN"))
            for (var area : com.eatzy.common.security.AdminArea.values()) names.add(area.authority());
        return names.stream().map(SimpleGrantedAuthority::new).toList();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "MANAGER,true,true,true",
        "CASHIER,true,true,false",
        "KITCHEN,false,true,false"
    })
    void staffDoWhatTheirRoleAllowsAtTheirStoreOnly(
            StoreRole role, boolean handles, boolean marksReady, boolean seesEarnings) throws Exception {
        as(new Actor("RESTAURANT", 50));
        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(20L, role));
        assertThat(statusOf("GET", "/orders/restaurant/20")).isEqualTo(200);
        assertThat(statusOf("GET", "/orders/10")).isEqualTo(200);
        for (String step : List.of("restaurant/accept", "restaurant/reject", "assign-driver"))
            assertThat(statusOf("PATCH", "/orders/10/" + step)).as(step).isEqualTo(handles ? 200 : 403);
        assertThat(statusOf("PATCH", "/orders/10/restaurant/ready")).isEqualTo(marksReady ? 200 : 403);
        assertThat(statusOf("GET", "/earnings/restaurant/20/total")).isEqualTo(seesEarnings ? 200 : 403);

        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(21L, role));
        assertThat(statusOf("GET", "/orders/restaurant/20")).isEqualTo(403);
        assertThat(statusOf("PATCH", "/orders/10/restaurant/ready")).isEqualTo(403);
    }

    @Test
    void anAdministratorSeesOnlyWhatTheirAreasNeed() throws Exception {
        asAdminOf(com.eatzy.common.security.AdminArea.PROMOTIONS);
        for (String path : List.of("/orders", "/orders/10", "/orders/restaurant/20", "/orders/customer/1", "/orders/driver/2"))
            assertThat(statusOf("GET", path)).as(path).isEqualTo(403);
        assertThat(statusOf("PATCH", "/orders/10/restaurant/accept")).isEqualTo(403);
        asAdminOf(com.eatzy.common.security.AdminArea.FINANCE);
        assertThat(statusOf("GET", "/orders/10")).isEqualTo(200);
        assertThat(statusOf("PATCH", "/orders/10/customer/cancel")).isEqualTo(403);
    }

    private void asAdminOf(com.eatzy.common.security.AdminArea area) {
        as(new Actor("ADMIN", 9));
        var jwt = ((JwtAuthenticationToken) SecurityContextHolder.getContext().getAuthentication()).getToken();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt,
                                List.of(
                                        new SimpleGrantedAuthority("ROLE_ADMIN"),
                                        new SimpleGrantedAuthority(area.authority()))));
    }

    private int statusOf(String verb, String path) throws Exception {
        return mvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
                                org.springframework.http.HttpMethod.valueOf(verb),
                                java.net.URI.create("/api/v1" + path)))
                .andReturn()
                .getResponse()
                .getStatus();
    }
}
