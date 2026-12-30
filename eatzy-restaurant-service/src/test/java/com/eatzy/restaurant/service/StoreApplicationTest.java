package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.AdminArea;
import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.domain.RestaurantType;
import com.eatzy.restaurant.dto.res.ResRestaurantDTO;
import com.eatzy.restaurant.kafka.RestaurantEventProducer;
import com.eatzy.restaurant.mapper.RestaurantMapper;
import com.eatzy.restaurant.repository.RestaurantRepository;
import com.eatzy.restaurant.repository.RestaurantStaffRepository;
import com.eatzy.restaurant.repository.RestaurantTypeRepository;

import org.junit.jupiter.api.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** From the application of an owner to the answer of an administrator. */
class StoreApplicationTest {
    private static final long OWNER = 7;

    private final RestaurantRepository restaurants = mock(RestaurantRepository.class);
    private final RestaurantEventProducer events = mock(RestaurantEventProducer.class);
    private final RestaurantMapper mapper = mock(RestaurantMapper.class);
    private final RestaurantTypeRepository types = mock(RestaurantTypeRepository.class);
    private final RestaurantService service =
            new RestaurantService(
                    restaurants, null, Map.of(), mapper, null, null, null, events, null, null, null, null, null,
                    null, mock(RestaurantStaffRepository.class), types);

    @BeforeEach
    void setup() {
        when(restaurants.save(any())).thenAnswer(call -> call.getArgument(0));
        when(mapper.convertToDTO(any())).thenAnswer(call -> new ResRestaurantDTO());
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    void as(long id, String... authorities) {
        var jwt = Jwt.withTokenValue("synthetic").header("alg", "none").subject("user").claim("user", Map.of("id", id)).build();
        SecurityContextHolder.getContext()
                .setAuthentication(new JwtAuthenticationToken(jwt, AuthorityUtils.createAuthorityList(authorities)));
    }

    void asOwner() {
        as(OWNER, "ROLE_RESTAURANT");
    }

    void asAdmin() {
        as(1, "ROLE_ADMIN", AdminArea.STORES.authority());
    }

    static Restaurant wanted() {
        return Restaurant.builder().name(" Phở Đậm Đà ").address("12 Lê Lợi, Quận 1").contactPhone("0901234567")
                .latitude(new BigDecimal("10.77")).longitude(new BigDecimal("106.70")).build();
    }

    Restaurant stored(String status) {
        var store = wanted();
        store.setId(5L);
        store.setOwnerId(OWNER);
        store.setSlug("pho");
        store.setStatus(status);
        when(restaurants.findById(5L)).thenReturn(Optional.of(store));
        return store;
    }

    @Test
    void anOwnerCannotApproveTheirOwnStoreWithTheApplication() throws Exception {
        asOwner();
        var store = wanted();
        store.setStatus("OPEN");
        store.setOwnerId(99L);
        store.setCommissionRate(BigDecimal.ZERO);
        store.setSlug("somebody-else");
        service.createRestaurant(store);
        assertThat(store.getStatus()).isEqualTo("PENDING");
        assertThat(store.getOwnerId()).isEqualTo(OWNER);
        assertThat(store.getCommissionRate()).isNull();
        assertThat(store.getName()).isEqualTo("Phở Đậm Đà");
        assertThat(store.getSlug()).isEqualTo("pho-dam-da");
        assertThatThrownBy(() -> service.approveRestaurant(5L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.rejectRestaurant(5L, "x")).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void anIncompleteApplicationIsRefusedAtOnce() {
        asOwner();
        var nowhere = wanted();
        nowhere.setLatitude(null);
        assertThatThrownBy(() -> service.createRestaurant(nowhere)).isInstanceOf(IdInvalidException.class);
        var silent = wanted();
        silent.setContactPhone("call me");
        assertThatThrownBy(() -> service.createRestaurant(silent)).isInstanceOf(IdInvalidException.class);
        verify(restaurants, never()).save(any());
    }

    @Test
    void aRefusedStoreGoesBackIntoReviewOnceItsOwnerChangedIt() throws Exception {
        var store = stored("PENDING");
        asAdmin();
        assertThatThrownBy(() -> service.rejectRestaurant(5L, " ")).isInstanceOf(IdInvalidException.class);
        service.rejectRestaurant(5L, " The photo is blurred ");
        assertThat(store.getStatus()).isEqualTo("REJECTED");
        assertThat(store.getRejectionReason()).isEqualTo("The photo is blurred");
        verify(events).publishRestaurantRejected(store);

        asOwner();
        service.updateRestaurant(Restaurant.builder().id(5L).description("New photo").build());
        assertThat(store.getStatus()).isEqualTo("PENDING");
        assertThat(store.getRejectionReason()).isNull();

        asAdmin();
        service.approveRestaurant(5L);
        assertThat(store.getStatus()).isEqualTo("APPROVED");
        verify(events).publishRestaurantApproved(store);
    }

    static RestaurantType type(Long id, String name) {
        return RestaurantType.builder().id(id).name(name).build();
    }

    static Restaurant withTypes(RestaurantType... wanted) {
        return Restaurant.builder().id(5L).restaurantTypes(List.of(wanted)).build();
    }

    @Test
    void onlyAnAdministratorMovesAnOpenStoreToOtherTypes() throws Exception {
        var store = stored("OPEN");
        var pizza = type(4L, "Pizza");
        store.setRestaurantTypes(List.of(type(1L, "Món Việt")));
        when(types.findByIdIn(List.of(4L))).thenReturn(List.of(pizza));

        asOwner();
        service.updateRestaurant(withTypes(type(4L, null)));
        assertThat(store.getRestaurantTypes()).extracting(RestaurantType::getId).containsExactly(1L);

        asAdmin();
        // The name in the request is not taken over
        service.updateRestaurant(withTypes(type(4L, "Something else")));
        assertThat(store.getRestaurantTypes()).containsExactly(pizza);
        // Not sent: they stay
        service.updateRestaurant(Restaurant.builder().id(5L).description("New").build());
        assertThat(store.getRestaurantTypes()).containsExactly(pizza);
        assertThat(store.getStatus()).isEqualTo("OPEN");
    }

    @Test
    void anUnknownTypeIsRefusedAndAnEmptyListTakesAllAway() throws Exception {
        var store = stored("OPEN");
        store.setRestaurantTypes(List.of(type(1L, "Món Việt")));
        asAdmin();
        assertThatThrownBy(() -> service.updateRestaurant(withTypes(type(99L, null)))).isInstanceOf(IdInvalidException.class);
        assertThatThrownBy(() -> service.updateRestaurant(withTypes(type(null, "Pizza")))).isInstanceOf(IdInvalidException.class);
        assertThat(store.getRestaurantTypes()).hasSize(1);
        service.updateRestaurant(withTypes());
        assertThat(store.getRestaurantTypes()).isEmpty();
    }

    @Test
    void aStoreThatIsAlreadyOpenIsNotDecidedAgain() {
        var store = stored("OPEN");
        asAdmin();
        assertThatThrownBy(() -> service.approveRestaurant(5L)).isInstanceOf(IdInvalidException.class);
        assertThatThrownBy(() -> service.rejectRestaurant(5L, "Too late")).isInstanceOf(IdInvalidException.class);
        assertThat(store.getStatus()).isEqualTo("OPEN");
        verifyNoInteractions(events);
    }

    @Test
    void everyStoreGetsAnAddressOfItsOwn() {
        var taken = Set.of("pho-24h", "pho-24h-2");
        assertThat(StoreSlug.of("Phở 24H!", taken::contains)).isEqualTo("pho-24h-3");
        assertThat(StoreSlug.of("Đà Nẵng Quán", taken::contains)).isEqualTo("da-nang-quan");
        assertThat(StoreSlug.of("寿司", taken::contains)).isEqualTo("store");
    }
}
