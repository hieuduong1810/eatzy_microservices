package com.eatzy.restaurant.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.dto.res.ResRestaurantDTO;
import com.eatzy.restaurant.kafka.RestaurantEventProducer;
import com.eatzy.restaurant.mapper.RestaurantMapper;
import com.eatzy.restaurant.repository.RestaurantRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RestaurantServiceTest {

    @Mock
    private RestaurantRepository restaurantRepository;
    @Mock
    private RestaurantMapper restaurantMapper;
    @Mock
    private RestaurantEventProducer restaurantEventProducer;
    @Mock
    private RecentSearches recentSearches;
    @Mock
    private com.eatzy.restaurant.ops.service.StoreViews storeViews;
    @Mock
    private com.eatzy.restaurant.designpattern.strategy.ranking.GuestRankingStrategy guestRankingStrategy;
    @Mock
    private NearbyCandidateReader nearbyCandidates;
    @Mock
    private com.eatzy.restaurant.repository.DishRepository dishes;
    @Mock
    private RankingRadius rankingRadius;
    @Mock
    private DeliveredOrders deliveredOrders;
    // other deps are not relevant for getRestaurantDTOBySlug
    @InjectMocks
    private RestaurantService restaurantService;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getRestaurantDTOBySlug_whenRestaurantExists_publishesEventIfAuthenticated() throws Exception {
        String slug = "pho-bo-gia-truyen-24h";
        Restaurant r = new Restaurant();
        r.setId(10L);
        r.setName("Phở Bò Gia Truyền 24h");
        r.setRestaurantTypes(List.of(com.eatzy.restaurant.domain.RestaurantType.builder().id(7L).name("Noodles").build()));
        when(restaurantRepository.findBySlug(slug)).thenReturn(Optional.of(r));

        ResRestaurantDTO dto = ResRestaurantDTO.builder().id(10L).name("Phở Bò").build();
        when(restaurantMapper.convertToDTO(r)).thenReturn(dto);
        when(recentSearches.clicked(123L, 10L)).thenReturn("RESTAURANT_CLICKED");

        // Prepare SecurityContext with Jwt principal containing user.id claim
        Jwt jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(3600), Map.of("alg", "none"), Map.of("user", Map.of("id", 123)));
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(jwt, "n/a", List.of());
        SecurityContext securityContext = SecurityContextHolder.createEmptyContext();
        securityContext.setAuthentication(auth);
        SecurityContextHolder.setContext(securityContext);

        ResRestaurantDTO result = restaurantService.getRestaurantDTOBySlug(slug);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(10L);
        verify(restaurantEventProducer, times(1)).publishSearchEvent(eq("RESTAURANT_VIEWED"), eq(123L), eq(10L), anyList());
        verify(storeViews).opened(r, 123L);
        verify(restaurantEventProducer, times(1)).publishSearchEvent(eq("RESTAURANT_CLICKED"), eq(123L), eq(10L), anyList());
    }

    @Test
    void getRestaurantDTOBySlug_whenNotFound_throwsIdInvalidException() {
        String slug = "not-found";
        when(restaurantRepository.findBySlug(slug)).thenReturn(Optional.empty());

        assertThrows(IdInvalidException.class, () -> restaurantService.getRestaurantDTOBySlug(slug));
        verifyNoInteractions(restaurantMapper);
    }

    @Test
    void anOwnerWhoLooksAtTheirOwnPageIsNotCounted() throws Exception {
        signInAsOwner();
        Restaurant shop = Restaurant.builder().id(10L).ownerId(123L).build();
        when(restaurantRepository.findBySlug("shop")).thenReturn(Optional.of(shop));
        restaurantService.getRestaurantDTOBySlug("shop");
        verifyNoInteractions(storeViews);
    }

    @Test
    void allRestaurantsAreSortedBeforeThePageIsCut() {
        nearby(3);
        when(dishes.lowestPrices(any(), any(), any())).thenReturn(List.of(price(1, 50_000), price(2, 20_000), price(3, 35_000)));
        when(deliveredOrders.byRestaurant()).thenReturn(Map.of(1L, 5L, 3L, 90L));
        assertThat(nearbyIds("lowestPrice", false, 0, 2)).containsExactly(2L, 3L);
        assertThat(nearbyIds("lowestPrice", false, 1, 2)).containsExactly(1L);
        assertThat(nearbyIds("totalOrders", true, 0, 1)).containsExactly(3L);
        assertThat(nearbyIds("totalOrders", true, 0, 3)).containsExactly(3L, 1L, 2L);
    }

    @Test
    void restaurantsWithoutAPriceComeLastAndWithoutTheOrderServiceTheRankingStays() {
        nearby(3);
        when(dishes.lowestPrices(any(), any(), any())).thenReturn(List.of(price(3, 20_000), price(2, 50_000)));
        when(deliveredOrders.byRestaurant()).thenReturn(null);
        assertThat(nearbyIds("lowestPrice", false, 0, 3)).containsExactly(3L, 2L, 1L);
        assertThat(nearbyIds("lowestPrice", true, 0, 3)).containsExactly(2L, 3L, 1L);
        assertThat(nearbyIds("totalOrders", true, 0, 3)).containsExactly(1L, 2L, 3L);
    }

    private void nearby(int count) {
        when(rankingRadius.km()).thenReturn(java.math.BigDecimal.TEN);
        when(nearbyCandidates.read(any())).thenReturn(List.of());
        when(guestRankingStrategy.calculateAndSort(any(), any(), any(), any())).thenAnswer(call -> {
            var ranked = new java.util.ArrayList<com.eatzy.restaurant.dto.res.ResRestaurantMagazineDTO>();
            for (long id = 1; id <= count; id++) {
                var shop = new com.eatzy.restaurant.dto.res.ResRestaurantMagazineDTO();
                shop.setId(id);
                ranked.add(shop);
            }
            return ranked;
        });
    }

    private List<Long> nearbyIds(String sort, boolean descending, int page, int size) {
        var by = org.springframework.data.domain.Sort.by(sort);
        var result = restaurantService.getNearbyRestaurants(java.math.BigDecimal.TEN, java.math.BigDecimal.TEN, null, null,
                org.springframework.data.domain.PageRequest.of(page, size, descending ? by.descending() : by));
        return ((List<?>) result.getResult()).stream()
                .map(shop -> ((com.eatzy.restaurant.dto.res.ResRestaurantMagazineDTO) shop).getId()).toList();
    }

    private static com.eatzy.restaurant.repository.DishRepository.LowestPrice price(long restaurant, long price) {
        return new com.eatzy.restaurant.repository.DishRepository.LowestPrice() {
            public Long getRestaurantId() { return restaurant; }
            public java.math.BigDecimal getPrice() { return java.math.BigDecimal.valueOf(price); }
        };
    }

    @Test
    void theOwnerChangesAndRemovesTheShopPictures() throws Exception {
        signInAsOwner();
        Restaurant stored = Restaurant.builder().id(10L).ownerId(123L).name("Shop").coverImageUrl("https://x.test/old").build();
        when(restaurantRepository.findById(10L)).thenReturn(Optional.of(stored));
        when(restaurantRepository.save(stored)).thenReturn(stored);

        restaurantService.updateRestaurant(Restaurant.builder().id(10L).avatarUrl("https://x.test/api/v1/files/a").build());
        assertThat(stored.getAvatarUrl()).isEqualTo("https://x.test/api/v1/files/a");
        assertThat(stored.getCoverImageUrl()).isEqualTo("https://x.test/old");

        restaurantService.updateRestaurant(Restaurant.builder().id(10L).coverImageUrl("").build());
        assertThat(stored.getCoverImageUrl()).isNull();
        assertThat(stored.getAvatarUrl()).isEqualTo("https://x.test/api/v1/files/a");
    }

    @Test
    void aPictureAddressThatIsNotAWebAddressIsRefused() {
        signInAsOwner();
        Restaurant stored = Restaurant.builder().id(10L).ownerId(123L).build();
        when(restaurantRepository.findById(10L)).thenReturn(Optional.of(stored));
        for (String address : List.of("javascript:alert(1)", "data:image/png;base64,AA", "https://x.test/" + "a".repeat(250)))
            assertThrows(IdInvalidException.class, () -> restaurantService.updateRestaurant(
                    Restaurant.builder().id(10L).avatarUrl(address).build()));
        verify(restaurantRepository, never()).save(any());
    }

    private static void signInAsOwner() {
        Jwt jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(3600), Map.of("alg", "none"),
                Map.of("user", Map.of("id", 123, "role", Map.of("name", "RESTAURANT"))));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(jwt, "n/a",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_RESTAURANT"))));
        SecurityContextHolder.setContext(context);
    }
}
