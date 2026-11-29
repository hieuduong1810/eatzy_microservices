package com.eatzy.interaction.kafka;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.eatzy.common.event.ReviewRatingChange;
import com.eatzy.interaction.designpattern.adapter.*;
import com.eatzy.interaction.designpattern.event.KafkaProducerService;
import com.eatzy.interaction.domain.Review;
import com.eatzy.interaction.dto.request.ReqReviewCreateDTO;
import com.eatzy.interaction.repository.*;
import com.eatzy.interaction.service.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringJUnitConfig(DurableEventsIntegrationTest.Config.class)
class ReviewRatingOutboxIntegrationTest {
    @Autowired ReviewRepository reviews;
    @Autowired EventOutboxRepository outbox;
    @Autowired DurableEvents events;
    @Autowired PlatformTransactionManager manager;
    ReviewService service;
    TransactionTemplate tx;
    OrderServiceClient orders;
    @BeforeEach void setup() {
        outbox.deleteAll(); reviews.deleteAll();
        tx = new TransactionTemplate(manager);
        orders = mock(OrderServiceClient.class);
        service = new ReviewService(reviews, mock(AuthServiceClient.class), orders,
                mock(RestaurantServiceClient.class), mock(UserScoringService.class), new KafkaProducerService(events));
        var jwt = Jwt.withTokenValue("test").header("alg","none").subject("review@example.test")
                .claim("user",Map.of("id",2L)).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    Review seed() {
        return reviews.saveAndFlush(Review.builder().orderId(100L).customerId(2L).targetId(10L)
                .reviewTarget("restaurant").targetName("Old name").rating(5).createdAt(Instant.now()).build());
    }
    List<ReviewRatingChange> changes() {
        return outbox.findAll().stream().filter(row -> row.getTopic().equals("review_rating_topic")).map(row -> {
            assertThat(row.getMessageKey()).isEqualTo("restaurant:10");
            try { return ReviewRatingChange.from(new ObjectMapper().readValue(row.getPayload(),new TypeReference<Map<String,Object>>(){})); }
            catch (Exception failure) { throw new AssertionError(failure); }
        }).toList();
    }
    @Test void creatingReviewPublishesStableIdentityAndCommittedVersion() {
        when(orders.getOrderById(100L)).thenReturn(Map.of("customer",Map.of("id",2L),"orderStatus","DELIVERED",
                "restaurant",Map.of("id",10L,"name","Original name")));
        var request = new ReqReviewCreateDTO(); var order = new ReqReviewCreateDTO.OrderDTO(); order.setId(100L);
        request.setOrder(order); request.setReviewTarget("restaurant"); request.setRating(5);
        tx.executeWithoutResult(status -> {
            try { service.createReview(request); } catch (Exception failure) { throw new IllegalStateException(failure); }
        });
        assertThat(changes()).hasSize(1);
        var review = reviews.findAll().get(0);
        assertThat(changes().get(0)).isEqualTo(new ReviewRatingChange(review.getId(),"restaurant",10,review.getVersion(),5,false));
    }
    @Test void editAndDeletePublishIncreasingVersionsWithTombstone() {
        var review = seed();
        tx.executeWithoutResult(status -> {
            try { service.updateReview(Review.builder().id(review.getId()).rating(1).targetName("Forged name").build()); }
            catch (Exception failure) { throw new IllegalStateException(failure); }
        });
        var changed = reviews.findById(review.getId()).orElseThrow();
        assertThat(changed.getTargetName()).isEqualTo("Old name");
        tx.executeWithoutResult(status -> {
            try { service.deleteReview(review.getId()); } catch (Exception failure) { throw new IllegalStateException(failure); }
        });
        assertThat(reviews.findById(review.getId())).isEmpty();
        assertThat(changes()).hasSize(2);
        assertThat(changes()).anySatisfy(change -> { assertThat(change.rating()).isEqualTo(1); assertThat(change.revision()).isEqualTo(changed.getVersion()); });
        assertThat(changes()).anySatisfy(change -> { assertThat(change.deleted()).isTrue(); assertThat(change.rating()).isNull(); assertThat(change.revision()).isEqualTo(changed.getVersion()+1); });
    }
    @Test void rolledBackEditDoesNotLeakRatingEventOrChangeReview() {
        var review = seed();
        tx.executeWithoutResult(status -> {
            try { service.updateReview(Review.builder().id(review.getId()).rating(1).build()); }
            catch (Exception failure) { throw new IllegalStateException(failure); }
            status.setRollbackOnly();
        });
        assertThat(reviews.findById(review.getId()).orElseThrow().getRating()).isEqualTo(5);
        assertThat(changes()).isEmpty();
    }
    @Test void commentOnlyDoesNotEmitARatingAndLegacyTargetIsNeverGuessed() {
        var review = seed();
        tx.executeWithoutResult(status -> {
            try { service.updateReview(Review.builder().id(review.getId()).comment("Updated").build()); }
            catch (Exception failure) { throw new IllegalStateException(failure); }
        });
        assertThat(changes()).isEmpty();
        var legacy = reviews.findById(review.getId()).orElseThrow(); legacy.setTargetId(null); reviews.saveAndFlush(legacy);
        final long id = legacy.getId();
        tx.executeWithoutResult(status -> {
            try { service.deleteReview(id); } catch (Exception failure) { throw new IllegalStateException(failure); }
        });
        assertThat(changes()).isEmpty();
    }
}
