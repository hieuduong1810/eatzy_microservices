package com.eatzy.interaction.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.dto.UserDisplay;
import com.eatzy.interaction.designpattern.adapter.*;
import com.eatzy.interaction.designpattern.event.KafkaProducerService;
import com.eatzy.interaction.domain.Review;
import com.eatzy.interaction.dto.response.ResReviewDTO;
import com.eatzy.interaction.repository.ReviewRepository;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.*;

import java.time.Instant;
import java.util.*;

class ReviewBatchTest {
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

    List<Review> data(int count) {
        return java.util.stream.LongStream.rangeClosed(1, count)
                .mapToObj(
                        id ->
                                Review.builder()
                                        .id(id)
                                        .customerId(id)
                                        .orderId(id + 1000)
                                        .reviewTarget("restaurant")
                                        .targetName("Restaurant")
                                        .rating(5)
                                        .comment("Comment " + id)
                                        .reply("Reply")
                                        .createdAt(Instant.parse("2026-10-31T00:00:00Z"))
                                        .build())
                .toList();
    }

    List<ResReviewDTO> list(List<Review> data) {
        when(rows.findByReviewTargetAndTargetName(
                        eq("restaurant"), eq("Restaurant"), any(Pageable.class)))
                .thenReturn(data);
        return service.getReviewsByTarget("restaurant", "Restaurant");
    }

    void displayNames() {
        when(auth.getUserDisplay(anyList()))
                .thenAnswer(
                        call -> {
                            List<Long> ids = call.getArgument(0);
                            var reversed = new ArrayList<>(ids);
                            Collections.reverse(reversed);
                            return reversed.stream()
                                    .map(id -> new UserDisplay(id, "User " + id))
                                    .toList();
                        });
    }

    @Test
    void oneHundredReviewersNeedOneMinimalDisplayRpcAndKeepWireOrder() {
        displayNames();
        var source = data(100);
        var result = list(source);
        assertThat(result)
                .extracting(ResReviewDTO::getId)
                .containsExactlyElementsOf(source.stream().map(Review::getId).toList());
        assertThat(result.get(0).getCustomer().getName()).isEqualTo("User 1");
        assertThat(result.get(99).getCustomer().getName()).isEqualTo("User 100");
        assertThat(result.get(0).getOrder().getId()).isEqualTo(1001L);
        assertThat(result.get(0).getComment()).isEqualTo("Comment 1");
        assertThat(result.get(0).getCreatedAt()).isEqualTo(source.get(0).getCreatedAt());
        verify(auth).getUserDisplay(source.stream().map(Review::getCustomerId).toList());
        verify(auth, never()).getUserById(anyLong());
        verifyNoInteractions(orders, restaurants);
    }

    @Test
    void repeatedReviewersAreDeduplicatedAcrossLegacyArrays() {
        displayNames();
        var source = data(100);
        source.forEach(review -> review.setCustomerId(review.getId() % 2 + 1));
        var result = list(source);
        assertThat(result).hasSize(100);
        verify(auth).getUserDisplay(List.of(2L, 1L));
        assertThat(result.get(0).getCustomer().getId()).isEqualTo(2L);
        verifyNoMoreInteractions(auth);
    }

    @Test
    void oversizedLegacyResultIsRejectedBeforeAnyDisplayRpc() {
        assertThatThrownBy(() -> list(data(101)))
                .isInstanceOfSatisfying(
                        org.springframework.web.server.ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(413));
        verify(rows)
                .findByReviewTargetAndTargetName(
                        "restaurant", "Restaurant", PageRequest.of(0, 101));
        verifyNoInteractions(auth);
    }

    @Test
    void deletedReviewerKeepsReviewDataWithNullCustomer() {
        when(auth.getUserDisplay(List.of(1L, 2L)))
                .thenReturn(List.of(new UserDisplay(1L, "Owner")));
        var result = list(data(2));
        assertThat(result.get(0).getCustomer().getName()).isEqualTo("Owner");
        assertThat(result.get(1).getCustomer()).isNull();
        assertThat(result.get(1).getComment()).isEqualTo("Comment 2");
    }

    @Test
    void invalidLegacyIdsCannotPoisonTheDisplayRequest() {
        displayNames();
        var source = data(3);
        source.get(1).setCustomerId(null);
        source.get(2).setCustomerId(-1L);
        var result = list(source);
        verify(auth).getUserDisplay(List.of(1L));
        assertThat(result.get(1).getCustomer()).isNull();
        assertThat(result.get(2).getCustomer()).isNull();
    }

    @Test
    void authOutageKeepsExistingNullDisplayFallbackWithoutFanout() {
        when(auth.getUserDisplay(anyList())).thenThrow(mock(feign.FeignException.class));
        var result = list(data(100));
        assertThat(result).hasSize(100).allSatisfy(dto -> assertThat(dto.getCustomer()).isNull());
        verify(auth).getUserDisplay(anyList());
        verify(auth, never()).getUserById(anyLong());
    }

    @Test
    void emptyResultsAndMissingReviewNeedNoAuthCall() {
        assertThat(list(List.of())).isEmpty();
        assertThat(service.convertToDTO(null)).isNull();
        assertThat(service.getReviewById(999L)).isNull();
        verifyNoInteractions(auth, orders, restaurants);
    }

    @Test
    void singleReviewAlsoUsesTheMinimalDisplayContract() {
        displayNames();
        var source = data(1).get(0);
        when(rows.findById(1L)).thenReturn(Optional.of(source));
        assertThat(service.getReviewById(1L).getCustomer().getName()).isEqualTo("User 1");
        verify(auth).getUserDisplay(List.of(1L));
        verify(auth, never()).getUserById(anyLong());
    }

    @Test
    void stableTargetPageRetainsPaginationAndOneBatchCall() {
        displayNames();
        var source = data(100);
        var pageable = PageRequest.of(1, 100, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        when(rows.findByReviewTargetIgnoreCaseAndTargetId("restaurant", 7L, pageable))
                .thenReturn(new PageImpl<>(source, pageable, 240));
        var result = service.getReviewsByTargetId("restaurant", 7L, PageRequest.of(1, 500));
        assertThat(result.getMeta().getPage()).isEqualTo(2);
        assertThat(result.getMeta().getPageSize()).isEqualTo(100);
        assertThat(result.getMeta().getTotal()).isEqualTo(240);
        assertThat(result.getMeta().getPages()).isEqualTo(3);
        assertThat((List<?>) result.getResult()).hasSize(100);
        verify(auth).getUserDisplay(anyList());
    }
}
