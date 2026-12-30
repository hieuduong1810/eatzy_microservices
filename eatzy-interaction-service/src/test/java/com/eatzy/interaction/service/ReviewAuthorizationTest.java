package com.eatzy.interaction.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.dto.StoreAccess;
import com.eatzy.common.security.StoreRole;
import com.eatzy.interaction.designpattern.adapter.*;
import com.eatzy.interaction.designpattern.event.KafkaProducerService;
import com.eatzy.interaction.domain.Review;
import com.eatzy.interaction.repository.ReviewRepository;

import org.junit.jupiter.api.*;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.*;

class ReviewAuthorizationTest {
    ReviewRepository rows = mock(ReviewRepository.class);
    RestaurantServiceClient restaurants = mock(RestaurantServiceClient.class);
    ReviewService service =
            new ReviewService(
                    rows,
                    mock(AuthServiceClient.class),
                    mock(OrderServiceClient.class),
                    restaurants,
                    mock(UserScoringService.class),
                    mock(KafkaProducerService.class));

    @BeforeEach
    void setup() {
        var r =
                Review.builder()
                        .id(1L)
                        .customerId(2L)
                        .targetId(10L)
                        .reviewTarget("restaurant")
                        .rating(4)
                        .build();
        when(rows.findById(1L)).thenReturn(Optional.of(r));
        when(rows.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    void login(long id, String role) {
        var jwt =
                Jwt.withTokenValue("test")
                        .header("alg", "RS256")
                        .claim("user", Map.of("id", id))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @Test
    void unrelatedCustomerCannotEditOrDeleteReview() {
        login(3, "CUSTOMER");
        var input = Review.builder().id(1L).comment("tampered").build();
        assertThatThrownBy(() -> service.updateReview(input))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThatThrownBy(() -> service.deleteReview(1L))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        verify(rows, never()).save(any());
        verify(rows, never()).deleteById(any());
    }

    @Test
    void customerCannotForgeRestaurantReply() {
        login(2, "CUSTOMER");
        assertThatThrownBy(
                        () -> service.updateReview(Review.builder().id(1L).reply("forged").build()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Test
    void owningRestaurantCanReplyButCannotChangeRating() throws Exception {
        login(4, "RESTAURANT");
        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(10L, StoreRole.OWNER));
        assertThat(
                        service.updateReview(Review.builder().id(1L).reply("Thank you").build())
                                .getReply())
                .isEqualTo("Thank you");
        assertThatThrownBy(() -> service.updateReview(Review.builder().id(1L).rating(5).build()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Test
    void restaurantReplyRecordsTimeAndDefaultsToManual() throws Exception {
        login(4, "RESTAURANT");
        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(10L, StoreRole.OWNER));
        service.updateReview(Review.builder().id(1L).reply("Cam on ban").build());
        var saved = rows.findById(1L).orElseThrow();
        assertThat(saved.getReplySource()).isEqualTo("MANUAL");
        assertThat(saved.getRepliedAt()).isNotNull();
        assertThat(saved.getAiDraftId()).isNull();
    }

    @Test
    void restaurantCanSendAiAssistedReplyLinkedToDraft() throws Exception {
        login(4, "RESTAURANT");
        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(10L, StoreRole.OWNER));
        service.updateReview(
                Review.builder().id(1L).reply("Cam on ban").replySource("AI_ASSISTED").aiDraftId(77L).build());
        var saved = rows.findById(1L).orElseThrow();
        assertThat(saved.getReplySource()).isEqualTo("AI_ASSISTED");
        assertThat(saved.getAiDraftId()).isEqualTo(77L);
    }

    @Test
    void replySourceOutsideKnownValuesIsRejectedWithoutChangingReview() {
        login(4, "RESTAURANT");
        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(10L, StoreRole.OWNER));
        assertThatThrownBy(
                        () ->
                                service.updateReview(
                                        Review.builder().id(1L).reply("x").replySource("SYSTEM").build()))
                .isInstanceOf(com.eatzy.common.exception.IdInvalidException.class);
        assertThat(rows.findById(1L).orElseThrow().getReply()).isNull();
        verify(rows, never()).save(any());
    }

    @Test
    void customerCommentEditDoesNotTouchReplyFields() throws Exception {
        login(2, "CUSTOMER");
        service.updateReview(Review.builder().id(1L).comment("ok").replySource("AI_ASSISTED").build());
        var saved = rows.findById(1L).orElseThrow();
        assertThat(saved.getReplySource()).isNull();
        assertThat(saved.getRepliedAt()).isNull();
    }

    @Test
    void anotherRestaurantCannotReply() {
        login(4, "RESTAURANT");
        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(11L, StoreRole.OWNER));
        assertThatThrownBy(
                        () ->
                                service.updateReview(
                                        Review.builder().id(1L).reply("other restaurant").build()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Test
    void authorCanEditOwnCommentWithoutChangingIdentity() throws Exception {
        login(2, "CUSTOMER");
        var output =
                service.updateReview(
                        Review.builder().id(1L).customerId(999L).comment("Updated").build());
        assertThat(output.getComment()).isEqualTo("Updated");
        assertThat(rows.findById(1L).orElseThrow().getCustomerId()).isEqualTo(2L);
    }

    @Test
    void ofTheStaffOnlyAManagerAnswersReviews() throws Exception {
        login(4, "RESTAURANT");
        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(10L, StoreRole.MANAGER));
        assertThat(service.updateReview(Review.builder().id(1L).reply("Thank you").build()).getReply())
                .isEqualTo("Thank you");
        for (StoreRole role : java.util.List.of(StoreRole.CASHIER, StoreRole.KITCHEN)) {
            when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(10L, role));
            assertThatThrownBy(() -> service.updateReview(Review.builder().id(1L).reply("No").build()))
                    .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
            assertThatThrownBy(
                            () ->
                                    service.getReviewsByMyRestaurant(
                                            null, org.springframework.data.domain.PageRequest.of(0, 10)))
                    .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        }
    }
}
