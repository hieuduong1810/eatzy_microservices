package com.eatzy.interaction.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.common.dto.StoreAccess;
import com.eatzy.common.security.StoreRole;
import com.eatzy.interaction.controller.ReviewController;
import com.eatzy.interaction.designpattern.adapter.*;
import com.eatzy.interaction.designpattern.event.KafkaProducerService;
import com.eatzy.interaction.domain.Review;
import com.eatzy.interaction.repository.ReviewRepository;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.domain.*;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.*;

class ReviewPagingHttpTest {
    final ReviewRepository rows = mock(ReviewRepository.class);
    final AuthServiceClient auth = mock(AuthServiceClient.class);
    final OrderServiceClient orders = mock(OrderServiceClient.class);
    final RestaurantServiceClient restaurants = mock(RestaurantServiceClient.class);
    final ReviewService service =
            new ReviewService(
                    rows,
                    auth,
                    orders,
                    restaurants,
                    mock(UserScoringService.class),
                    mock(KafkaProducerService.class));
    MockMvc mvc;

    @BeforeEach
    void setup() {
        var resolver = new PageableHandlerMethodArgumentResolver();
        resolver.setOneIndexedParameters(true);
        resolver.setMaxPageSize(1000);
        mvc =
                MockMvcBuilders.standaloneSetup(new ReviewController(service))
                        .setCustomArgumentResolvers(resolver)
                        .setMessageConverters(
                                new org.springframework.http.converter.json
                                        .MappingJackson2HttpMessageConverter(
                                        new com.fasterxml.jackson.databind.ObjectMapper()
                                                .findAndRegisterModules()))
                        .setControllerAdvice(
                                new com.eatzy.common.exception.GlobalException(),
                                new com.eatzy.common.config.FormatRestResponse())
                        .build();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    List<Review> data(int size) {
        return java.util.stream.LongStream.rangeClosed(1, size)
                .mapToObj(
                        id ->
                                Review.builder()
                                        .id(id)
                                        .customerId(1L)
                                        .orderId(7L)
                                        .reviewTarget("restaurant")
                                        .build())
                .toList();
    }

    Pageable page(int index, int size) {
        return PageRequest.of(index, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
    }

    @Test
    void publicNamePageUsesOneBasedWireMetaAndCapsDatabaseRequest() throws Exception {
        when(rows.findPageByReviewTargetAndTargetName("restaurant", "R", page(1, 100)))
                .thenReturn(new PageImpl<>(data(25), page(1, 100), 125));
        mvc.perform(
                        get("/api/v1/reviews/target/paginated")
                                .param("reviewTarget", "restaurant")
                                .param("targetName", "R")
                                .param("page", "2")
                                .param("size", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.meta.page").value(2))
                .andExpect(jsonPath("$.data.meta.pageSize").value(100))
                .andExpect(jsonPath("$.data.meta.total").value(125))
                .andExpect(jsonPath("$.data.result.length()").value(25));
        verify(rows).findPageByReviewTargetAndTargetName("restaurant", "R", page(1, 100));
        verify(auth).getUserDisplay(List.of(1L));
    }

    @ParameterizedTest
    @CsvSource({"CUSTOMER,1", "DRIVER,2", "RESTAURANT,3"})
    void eachOrderParticipantMayReadItsOrderPage(String role, long actor) throws Exception {
        as(actor, role);
        order();
        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(9L, StoreRole.OWNER));
        when(rows.findPageByOrderId(7L, page(0, 100)))
                .thenReturn(new PageImpl<>(data(2), page(0, 100), 2));
        mvc.perform(get("/api/v1/reviews/order/7/paginated").param("size", "500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.meta.total").value(2));
    }

    @ParameterizedTest
    @CsvSource({"CUSTOMER,4,9", "RESTAURANT,3,10"})
    void unrelatedCustomerOrRestaurantCannotReadOrderPage(
            String role, long actor, long ownRestaurant) throws Exception {
        as(actor, role);
        order();
        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(ownRestaurant, StoreRole.OWNER));
        mvc.perform(get("/api/v1/reviews/order/7/paginated")).andExpect(status().isForbidden());
        verifyNoInteractions(rows, auth);
    }

    @Test
    void customerPageIsScopedBeforeAnyQueryAndAdminRetainsAccess() throws Exception {
        as(1, "CUSTOMER");
        mvc.perform(get("/api/v1/reviews/customer/2/paginated")).andExpect(status().isForbidden());
        verifyNoInteractions(rows, auth);
        as(3, "ADMIN");
        when(rows.findPageByCustomerId(2L, page(0, 20)))
                .thenReturn(new PageImpl<>(data(1), page(0, 20), 1));
        mvc.perform(get("/api/v1/reviews/customer/2/paginated")).andExpect(status().isOk());
    }

    @Test
    void legacyNameArrayRejectsOversizeWithoutTruncatingOrCallingAuth() throws Exception {
        when(rows.findByReviewTargetAndTargetName("restaurant", "R", PageRequest.of(0, 101)))
                .thenReturn(data(101));
        mvc.perform(
                        get("/api/v1/reviews/target")
                                .param("reviewTarget", "restaurant")
                                .param("targetName", "R"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.statusCode").value(413))
                .andExpect(
                        jsonPath("$.message")
                                .value(org.hamcrest.Matchers.containsString("target/paginated")));
        verifyNoInteractions(auth);
    }

    @Test
    void legacyCustomerAndOrderArraysHaveTheSameBound() throws Exception {
        as(1, "CUSTOMER");
        order();
        when(rows.findByCustomerId(1L, PageRequest.of(0, 101))).thenReturn(data(101));
        when(rows.findByOrderId(7L, PageRequest.of(0, 101))).thenReturn(data(101));
        mvc.perform(get("/api/v1/reviews/customer/1")).andExpect(status().isPayloadTooLarge());
        mvc.perform(get("/api/v1/reviews/order/7")).andExpect(status().isPayloadTooLarge());
        verifyNoInteractions(auth);
    }

    @Test
    void invalidTargetAndNameAreRejectedBeforeAnyDatabaseOrRpc() throws Exception {
        mvc.perform(
                        get("/api/v1/reviews/target/paginated")
                                .param("reviewTarget", "unknown")
                                .param("targetName", "R"))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        get("/api/v1/reviews/target/paginated")
                                .param("reviewTarget", "restaurant")
                                .param("targetName", " "))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        get("/api/v1/reviews/target/paginated")
                                .param("reviewTarget", "restaurant")
                                .param("targetName", "R".repeat(256)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(rows, auth, orders, restaurants);
    }

    @Test
    void existingAllReviewsAndOwnerPagesAlsoCapTheDatabasePageSize() throws Exception {
        when(rows.findAll(
                        nullable(org.springframework.data.jpa.domain.Specification.class),
                        any(Pageable.class)))
                .thenAnswer(call -> new PageImpl<>(List.of(), call.getArgument(1), 0));
        service.getAllReviews(null, PageRequest.of(0, 500));
        as(3, "RESTAURANT");
        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(9L, StoreRole.OWNER));
        service.getReviewsByMyRestaurant(null, PageRequest.of(0, 500));
        var pages = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(rows, times(2))
                .findAll(
                        nullable(org.springframework.data.jpa.domain.Specification.class),
                        pages.capture());
        assertThat(pages.getAllValues())
                .allSatisfy(p -> assertThat(p.getPageSize()).isEqualTo(100));
    }

    private void order() {
        when(orders.getOrderById(7L))
                .thenReturn(
                        Map.of(
                                "customer",
                                Map.of("id", 1),
                                "driver",
                                Map.of("id", 2),
                                "restaurant",
                                Map.of("id", 9)));
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {-1, 401, 403, 404, 500})
    void internalOrderFailuresCannotMasqueradeAsBrowserAuthenticationErrors(int internalStatus)
            throws Exception {
        as(1, "CUSTOMER");
        var failure = mock(feign.FeignException.class);
        when(failure.status()).thenReturn(internalStatus);
        when(failure.getMessage()).thenReturn("DO_NOT_RETURN_PRIVATE_DOWNSTREAM_BODY");
        when(orders.getOrderById(7L)).thenThrow(failure);
        var response =
                mvc.perform(get("/api/v1/reviews/order/7/paginated"))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(jsonPath("$.statusCode").value(503))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(response).doesNotContain("DO_NOT_RETURN_PRIVATE_DOWNSTREAM_BODY");
        verifyNoInteractions(rows, auth);
    }

    static void as(long id, String role) {
        var jwt =
                Jwt.withTokenValue("fixture")
                        .header("alg", "RS256")
                        .claim("user", Map.of("id", id))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt, authorities(role)));
    }

    /** A main administrator has every area. */
    private static List<SimpleGrantedAuthority> authorities(String role) {
        var names = new java.util.ArrayList<>(List.of("ROLE_" + role));
        if (role.equals("ADMIN"))
            for (var area : com.eatzy.common.security.AdminArea.values()) names.add(area.authority());
        return names.stream().map(SimpleGrantedAuthority::new).toList();
    }
}
