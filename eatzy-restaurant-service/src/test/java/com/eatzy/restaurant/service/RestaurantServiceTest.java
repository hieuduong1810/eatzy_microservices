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
