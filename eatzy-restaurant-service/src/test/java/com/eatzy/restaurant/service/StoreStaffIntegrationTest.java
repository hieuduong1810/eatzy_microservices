package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.dto.StaffAccount;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.StoreRight;
import com.eatzy.common.security.StoreRole;
import com.eatzy.restaurant.client.AuthServiceClient;
import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.dto.req.ReqDishDTO;
import com.eatzy.restaurant.repository.*;
import com.eatzy.restaurant.staff.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Who may do what at a store, through the filter that every request passes. */
@SpringJUnitConfig({StockReservationIntegrationTest.Config.class, StoreStaffIntegrationTest.Config.class})
class StoreStaffIntegrationTest {
    private static final long OWNER = 1, MEMBER = 50;

    @Configuration
    @Import({DishService.class, DishCategoryService.class, StaffService.class})
    static class Config {
        @Bean
        RestaurantService restaurantLookup(RestaurantRepository restaurants) {
            var lookup = mock(RestaurantService.class);
            when(lookup.getRestaurantOf(anyLong()))
                    .thenAnswer(call -> restaurants.findByMember(call.getArgument(0)).orElse(null));
            return lookup;
        }

        @Bean
        AuthServiceClient accounts() {
            return mock(AuthServiceClient.class);
        }
    }

    @Autowired StaffService service;
    @Autowired DishService dishService;
    @Autowired RestaurantStaffRepository staff;
    @Autowired RestaurantRepository restaurants;
    @Autowired DishRepository dishes;
    @Autowired AuthServiceClient accounts;
    Restaurant store, other;
    Dish dish, foreign;

    @BeforeEach
    void setup() {
        clean();
        store = restaurants.saveAndFlush(Restaurant.builder().name("Store").slug("store").ownerId(OWNER).build());
        other = restaurants.saveAndFlush(Restaurant.builder().name("Other").slug("other").ownerId(2L).build());
        dish = dish(store);
        foreign = dish(other);
        reset(accounts);
        when(accounts.create(any())).thenReturn(new StaffAccount(MEMBER, "Lan", "lan@example.test", null));
        when(accounts.display(any())).thenReturn(List.of(new StaffAccount(MEMBER, "Lan", "lan@example.test", null)));
    }

    @AfterEach
    void clean() {
        SecurityContextHolder.clearContext();
        staff.deleteAll();
        dishes.deleteAll();
        restaurants.deleteAll();
    }

    Dish dish(Restaurant restaurant) {
        return dishes.saveAndFlush(
                Dish.builder().restaurant(restaurant).name("Phở").price(BigDecimal.TEN).availabilityQuantity(5).build());
    }

    /** Signs in and goes through the filter, as a request does. */
    void as(long userId) throws Exception {
        var jwt = Jwt.withTokenValue("synthetic").header("alg", "none").subject("user").claim("user", Map.of("id", userId)).build();
        SecurityContextHolder.getContext()
                .setAuthentication(new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_RESTAURANT"))));
        new StoreStaffFilter(staff).doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), new MockFilterChain());
    }

    RestaurantStaff member(StoreRole role) {
        return staff.saveAndFlush(new RestaurantStaff(store.getId(), MEMBER, role));
    }

    StaffService.NewStaff lan(StoreRole role) {
        return new StaffService.NewStaff("Lan", "lan@example.test", null, "secret-word", role);
    }

    ReqDishDTO newPrice(Dish of) {
        var request = new ReqDishDTO();
        request.setId(of.getId());
        request.setPrice(BigDecimal.valueOf(20));
        return request;
    }

    @ParameterizedTest
    @EnumSource(StoreRole.class)
    void aRoleGivesItsRightsAtItsOwnStoreOnly(StoreRole role) throws Exception {
        if (role == StoreRole.OWNER) as(OWNER);
        else {
            member(role);
            as(MEMBER);
        }
        for (StoreRight right : StoreRight.values()) {
            assertThat(CatalogAccess.may(store, right)).as(right.name()).isEqualTo(role.may(right));
            assertThat(CatalogAccess.may(other, right)).as(right.name()).isFalse();
        }
        assertThat(service.access().role()).isEqualTo(role);
        assertThat(service.access().restaurantId()).isEqualTo(store.getId());
    }

    @ParameterizedTest
    @CsvSource({"MANAGER,true", "CASHIER,false", "KITCHEN,false"})
    void everybodyTurnsADishOffButOnlyAManagerChangesThePrice(StoreRole role, boolean mayEdit) throws Exception {
        member(role);
        as(MEMBER);
        dishService.setAvailability(dish.getId(), 0);
        assertThat(dishes.findById(dish.getId()).orElseThrow().getAvailabilityQuantity()).isZero();
        if (mayEdit) dishService.updateDishWithMenuOptions(newPrice(dish));
        else
            assertThatThrownBy(() -> dishService.updateDishWithMenuOptions(newPrice(dish)))
                    .isInstanceOf(AccessDeniedException.class);
        assertThat(dishes.findById(dish.getId()).orElseThrow().getPrice())
                .isEqualByComparingTo(mayEdit ? "20" : "10");
        assertThatThrownBy(() -> dishService.setAvailability(foreign.getId(), 0))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> dishService.setAvailability(dish.getId(), -1)).isInstanceOf(IdInvalidException.class);
    }

    @Test
    void theOwnerAddsSomebodyWhoCanThenSignIn() throws Exception {
        as(OWNER);
        var added = service.add(lan(StoreRole.CASHIER));
        assertThat(added.role()).isEqualTo(StoreRole.CASHIER);
        assertThat(added.isActive()).isTrue();
        var order = inOrder(accounts);
        order.verify(accounts).create(any());
        order.verify(accounts).setActive(MEMBER, true);
        assertThat(service.list()).singleElement().satisfies(one -> assertThat(one.email()).isEqualTo("lan@example.test"));
        assertThat(service.team(store.getId())).extracting(m -> m.userId()).containsExactly(OWNER, MEMBER);
    }

    @ParameterizedTest
    @EnumSource(value = StoreRole.class, names = "OWNER", mode = EnumSource.Mode.EXCLUDE)
    void staffCannotAddOrChangeStaff(StoreRole role) throws Exception {
        var member = member(role);
        as(MEMBER);
        assertThatThrownBy(service::list).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.add(lan(StoreRole.MANAGER))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.change(member.getId(), new StaffService.Change(StoreRole.MANAGER, null)))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(accounts);
    }

    @Test
    void nobodyBecomesASecondOwnerAndAnotherStoreIsOutOfReach() throws Exception {
        var member = member(StoreRole.CASHIER);
        as(OWNER);
        assertThatThrownBy(() -> service.add(lan(StoreRole.OWNER))).isInstanceOf(IdInvalidException.class);
        assertThatThrownBy(() -> service.add(lan(null))).isInstanceOf(IdInvalidException.class);
        assertThatThrownBy(() -> service.change(member.getId(), new StaffService.Change(StoreRole.OWNER, null)))
                .isInstanceOf(IdInvalidException.class);
        as(2);
        assertThatThrownBy(() -> service.change(member.getId(), new StaffService.Change(null, false)))
                .isInstanceOf(IdInvalidException.class);
        assertThat(service.list()).isEmpty();
    }

    @Test
    void aLockAndANewRoleCountAtTheNextRequest() throws Exception {
        var member = member(StoreRole.CASHIER);
        as(OWNER);
        assertThat(service.change(member.getId(), new StaffService.Change(StoreRole.KITCHEN, null)).role())
                .isEqualTo(StoreRole.KITCHEN);
        verify(accounts, never()).setActive(anyLong(), anyBoolean());
        as(MEMBER);
        assertThat(CatalogAccess.may(store, StoreRight.MANAGE_STOCK)).isTrue();
        assertThat(CatalogAccess.may(store, StoreRight.HANDLE_ORDERS)).isFalse();

        as(OWNER);
        assertThat(service.change(member.getId(), new StaffService.Change(null, false)).isActive()).isFalse();
        verify(accounts).setActive(MEMBER, false);
        as(MEMBER);
        assertThat(CatalogAccess.may(store, StoreRight.VIEW_ORDERS)).isFalse();
        assertThatThrownBy(service::access).isInstanceOf(IdInvalidException.class);

        as(OWNER);
        assertThat(service.change(member.getId(), new StaffService.Change(null, true)).isActive()).isTrue();
        assertThat(service.team(store.getId())).hasSize(2);
    }

    @Test
    void aLockHoldsAtTheStoreEvenWhenTheAccountServiceIsAway() throws Exception {
        var member = member(StoreRole.MANAGER);
        doThrow(new IllegalStateException("away")).when(accounts).setActive(anyLong(), anyBoolean());
        as(OWNER);
        assertThatThrownBy(() -> service.change(member.getId(), new StaffService.Change(null, false)))
                .hasMessage("away");
        as(MEMBER);
        assertThat(CatalogAccess.may(store, StoreRight.VIEW_ORDERS)).isFalse();
    }

    @Test
    void anAccountThatCannotBeUnlockedIsTakenBack() throws Exception {
        doThrow(new IllegalStateException("away")).when(accounts).setActive(anyLong(), anyBoolean());
        as(OWNER);
        assertThatThrownBy(() -> service.add(lan(StoreRole.CASHIER))).hasMessage("away");
        verify(accounts).discard(MEMBER);
        assertThat(staff.count()).isZero();
    }

    @Test
    void theAppsReadTheseNames() throws Exception {
        as(OWNER);
        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        assertThat(json.writeValueAsString(service.add(lan(StoreRole.CASHIER))))
                .contains("\"isActive\":true", "\"role\":\"CASHIER\"", "\"phoneNumber\":null")
                .doesNotContain("secret-word", "\"active\"");
        assertThat(json.readValue("{\"isActive\":false}", StaffService.Change.class).isActive()).isFalse();
        assertThat(json.writeValueAsString(service.access())).contains("\"role\":\"OWNER\"", "\"MANAGE_STAFF\"");
        assertThat(lan(StoreRole.CASHIER).toString()).doesNotContain("secret-word");
    }
}
