package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.dto.req.ReqDishDTO;
import com.eatzy.restaurant.repository.*;

import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.context.annotation.*;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.*;

/** No outer test transaction: observe committed state after the service proxy returns/throws. */
@SpringJUnitConfig({
    StockReservationIntegrationTest.Config.class,
    CatalogWriteAtomicityIntegrationTest.Config.class
})
class CatalogWriteAtomicityIntegrationTest {
    @Autowired DishService service;
    @Autowired DishRepository dishes;
    @Autowired DishCategoryRepository categories;
    @Autowired RestaurantRepository restaurants;
    @Autowired RestaurantService restaurantLookup;
    @Autowired EntityManagerFactory emf;
    @Autowired StockReservationRepository reservations;

    @Autowired
    @Qualifier("menuOptionGroupRepository")
    MenuOptionGroupRepository actualGroups;

    @Autowired
    @Qualifier("menuOptionRepository")
    MenuOptionRepository actualOptions;

    @Autowired
    @Qualifier("gatedGroups")
    MenuOptionGroupRepository groups;

    @Autowired
    @Qualifier("gatedOptions")
    MenuOptionRepository options;

    Dish own, foreign;
    MenuOptionGroup ownGroup, foreignGroup;
    MenuOption ownOption, foreignOption;

    @Configuration
    @Import({DishService.class, DishCategoryService.class})
    static class Config {
        @Bean
        RestaurantService restaurantLookup() {
            return mock(RestaurantService.class);
        }

        @Bean
        @Primary
        MenuOptionGroupRepository gatedGroups(
                @Qualifier("menuOptionGroupRepository") MenuOptionGroupRepository delegate) {
            return mock(
                    MenuOptionGroupRepository.class,
                    org.mockito.AdditionalAnswers.delegatesTo(delegate));
        }

        @Bean
        @Primary
        MenuOptionRepository gatedOptions(
                @Qualifier("menuOptionRepository") MenuOptionRepository delegate) {
            return mock(
                    MenuOptionRepository.class,
                    org.mockito.AdditionalAnswers.delegatesTo(delegate));
        }
    }

    @BeforeEach
    void setup() {
        reset(groups, options, restaurantLookup);
        clearData();
        own = seed("own", 1);
        foreign = seed("foreign", 2);
        ownGroup = group(own, "Size");
        foreignGroup = group(foreign, "Other");
        ownOption = option(ownGroup, "Regular");
        foreignOption = option(foreignGroup, "Foreign");
        when(restaurantLookup.getRestaurantByOwnerId(1L))
                .thenAnswer(c -> restaurants.findById(own.getRestaurant().getId()).orElse(null));
        var jwt =
                Jwt.withTokenValue("synthetic")
                        .header("alg", "none")
                        .subject("owner")
                        .claim("user", Map.of("id", 1L))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt, List.of(new SimpleGrantedAuthority("ROLE_RESTAURANT"))));
    }

    @AfterEach
    void clean() {
        reset(groups, options);
        clearData();
        SecurityContextHolder.clearContext();
    }

    void clearData() {
        reservations.deleteAll();
        actualOptions.deleteAll();
        actualGroups.deleteAll();
        dishes.deleteAll();
        categories.deleteAll();
        restaurants.deleteAll();
    }

    Dish seed(String slug, long owner) {
        var r =
                restaurants.saveAndFlush(
                        Restaurant.builder().slug(slug).name(slug).ownerId(owner).build());
        return dishes.saveAndFlush(
                Dish.builder()
                        .restaurant(r)
                        .name(slug)
                        .price(BigDecimal.TEN)
                        .availabilityQuantity(7)
                        .build());
    }

    MenuOptionGroup group(Dish dish, String name) {
        return actualGroups.saveAndFlush(
                MenuOptionGroup.builder()
                        .dish(dish)
                        .groupName(name)
                        .minChoices(0)
                        .maxChoices(1)
                        .build());
    }

    MenuOption option(MenuOptionGroup group, String name) {
        return actualOptions.saveAndFlush(
                MenuOption.builder()
                        .menuOptionGroup(group)
                        .name(name)
                        .priceAdjustment(BigDecimal.ONE)
                        .isAvailable(true)
                        .build());
    }

    ReqDishDTO request() {
        var dto = new ReqDishDTO();
        dto.setId(own.getId());
        dto.setName("attempted");
        dto.setPrice(BigDecimal.valueOf(20));
        dto.setAvailabilityQuantity(0);
        return dto;
    }

    @Test
    void unusedDishDeletionRemovesItsOwnGroupsAndOptionsTogether() throws Exception {
        service.deleteDish(own.getId());
        assertThat(dishes.existsById(own.getId())).isFalse();
        assertThat(actualGroups.existsById(ownGroup.getId())).isFalse();
        assertThat(actualOptions.existsById(ownOption.getId())).isFalse();
        assertThat(dishes.existsById(foreign.getId())).isTrue();
        assertThat(actualGroups.existsById(foreignGroup.getId())).isTrue();
        assertThat(actualOptions.existsById(foreignOption.getId())).isTrue();
    }

    @Test
    void stockHistoryRejectsDeletionBeforeAnyChildRowsAreRemoved() {
        for (String state : List.of("RESERVED", "CONSUMED", "RELEASED")) {
            var receipt = new StockReservation();
            receipt.setOrderId(900L);
            receipt.setRestaurantId(own.getRestaurant().getId());
            receipt.setState(state);
            receipt.setQuantities(new TreeMap<>(Map.of(own.getId(), 1)));
            reservations.saveAndFlush(receipt);
            assertThatThrownBy(() -> service.deleteDish(own.getId()))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                    .hasMessageContaining("409").hasMessageContaining("stock history");
            assertThat(dishes.existsById(own.getId())).isTrue();
            assertThat(actualGroups.existsById(ownGroup.getId())).isTrue();
            assertThat(actualOptions.existsById(ownOption.getId())).isTrue();
            assertThat(reservations.existsById(900L)).isTrue();
            reservations.deleteAll();
        }
    }

    @Test
    void foreignOwnerCannotDeleteDishOrItsNestedOptions() {
        assertThatThrownBy(() -> service.deleteDish(foreign.getId()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(dishes.existsById(foreign.getId())).isTrue();
        assertThat(actualGroups.existsById(foreignGroup.getId())).isTrue();
        assertThat(actualOptions.existsById(foreignOption.getId())).isTrue();
    }

    ReqDishDTO.MenuOptionGroup groupRequest(
            Long id, List<ReqDishDTO.MenuOptionGroup.MenuOption> choices) {
        return new ReqDishDTO.MenuOptionGroup(id, "Changed group", 0, 1, choices);
    }

    ReqDishDTO.MenuOptionGroup.MenuOption optionRequest(Long id, Boolean available) {
        return new ReqDishDTO.MenuOptionGroup.MenuOption(
                id, "Changed option", BigDecimal.valueOf(2), available);
    }

    List<String> snapshot() {
        var result = new ArrayList<String>();
        dishes.findAll().stream()
                .sorted(Comparator.comparing(Dish::getId))
                .forEach(
                        d ->
                                result.add(
                                        "dish:"
                                                + d.getId()
                                                + ":"
                                                + d.getName()
                                                + ":"
                                                + d.getPrice()
                                                + ":"
                                                + d.getAvailabilityQuantity()
                                                + ":"
                                                + d.getVersion()));
        actualGroups.findAll().stream()
                .sorted(Comparator.comparing(MenuOptionGroup::getId))
                .forEach(
                        g ->
                                result.add(
                                        "group:"
                                                + g.getId()
                                                + ":"
                                                + g.getGroupName()
                                                + ":"
                                                + g.getMinChoices()
                                                + ":"
                                                + g.getMaxChoices()));
        actualOptions.findAll().stream()
                .sorted(Comparator.comparing(MenuOption::getId))
                .forEach(
                        o ->
                                result.add(
                                        "option:"
                                                + o.getId()
                                                + ":"
                                                + o.getName()
                                                + ":"
                                                + o.getPriceAdjustment()
                                                + ":"
                                                + o.getIsAvailable()));
        return result;
    }

    @Test
    void lateCheckedExceptionRollsBackAnAlreadyFlushedDishUpdate() {
        var before = snapshot();
        var calls = new AtomicInteger();
        var flushed = new AtomicBoolean();
        doAnswer(
                        call -> {
                            if (calls.incrementAndGet() == 2) {
                                dishes.flush();
                                var em =
                                        Objects.requireNonNull(
                                                EntityManagerFactoryUtils
                                                        .getTransactionalEntityManager(emf));
                                assertThat(
                                                em.createNativeQuery(
                                                                "select name from dishes where id="
                                                                        + own.getId())
                                                        .getSingleResult())
                                        .isEqualTo("attempted");
                                flushed.set(true);
                                return Optional.empty();
                            }
                            return actualGroups.findById(ownGroup.getId());
                        })
                .when(groups)
                .findById(ownGroup.getId());
        var dto = request();
        dto.setMenuOptionGroups(List.of(groupRequest(ownGroup.getId(), null)));
        assertThatThrownBy(() -> service.updateDishWithMenuOptions(dto))
                .isInstanceOf(IdInvalidException.class);
        assertThat(flushed).isTrue();
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void lateCheckedExceptionAfterAChildWriteRollsBackTheEntireTree() {
        var second = option(ownGroup, "Second");
        var before = snapshot();
        var calls = new AtomicInteger();
        var flushed = new AtomicBoolean();
        doAnswer(
                        call -> {
                            if (calls.incrementAndGet() == 2) {
                                actualOptions.flush();
                                var em =
                                        Objects.requireNonNull(
                                                EntityManagerFactoryUtils
                                                        .getTransactionalEntityManager(emf));
                                assertThat(
                                                em.createNativeQuery(
                                                                "select name from menu_options"
                                                                        + " where id="
                                                                        + ownOption.getId())
                                                        .getSingleResult())
                                        .isEqualTo("Changed option");
                                flushed.set(true);
                                return Optional.empty();
                            }
                            return actualOptions.findById(second.getId());
                        })
                .when(options)
                .findById(second.getId());
        var dto = request();
        dto.setMenuOptionGroups(
                List.of(
                        groupRequest(
                                ownGroup.getId(),
                                List.of(
                                        optionRequest(ownOption.getId(), false),
                                        optionRequest(second.getId(), true)))));
        assertThatThrownBy(() -> service.updateDishWithMenuOptions(dto))
                .isInstanceOf(IdInvalidException.class);
        assertThat(flushed).isTrue();
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void createFailureAfterTreeInsertsRollsBackDishGroupAndOption() {
        var before = snapshot();
        var flushed = new AtomicBoolean();
        failOptionAfterFlush(flushed);
        var dto = request();
        dto.setId(null);
        dto.setName("new dish");
        dto.setMenuOptionGroups(List.of(groupRequest(null, List.of(optionRequest(null, null)))));
        assertThatThrownBy(() -> service.createDishWithMenuOptions(dto))
                .isInstanceOf(IllegalStateException.class);
        assertThat(flushed).isTrue();
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void updateFailureAfterOptionWriteRollsBackParentAndChildren() {
        var before = snapshot();
        var flushed = new AtomicBoolean();
        failOptionAfterFlush(flushed);
        var dto = request();
        dto.setMenuOptionGroups(
                List.of(
                        groupRequest(
                                ownGroup.getId(),
                                List.of(optionRequest(ownOption.getId(), false)))));
        assertThatThrownBy(() -> service.updateDishWithMenuOptions(dto))
                .isInstanceOf(IllegalStateException.class);
        assertThat(flushed).isTrue();
        assertThat(snapshot()).isEqualTo(before);
    }

    void failOptionAfterFlush(AtomicBoolean flushed) {
        doAnswer(
                        call -> {
                            actualOptions.saveAndFlush(call.getArgument(0));
                            flushed.set(true);
                            throw new IllegalStateException(
                                    "Synthetic failure after child SQL write");
                        })
                .when(options)
                .save(any(MenuOption.class));
    }

    @Test
    void aNewOptionOnUpdateDefaultsAvailableWhileExplicitFalseRemainsFalse() throws Exception {
        var dto = new ReqDishDTO();
        dto.setId(own.getId());
        dto.setMenuOptionGroups(
                List.of(
                        groupRequest(
                                ownGroup.getId(),
                                List.of(optionRequest(null, null), optionRequest(null, false)))));
        service.updateDishWithMenuOptions(dto);
        var stored = actualOptions.findByMenuOptionGroupId(ownGroup.getId());
        assertThat(stored).hasSize(2);
        assertThat(stored)
                .extracting(MenuOption::getIsAvailable)
                .containsExactlyInAnyOrder(true, false);
        assertThat(dishes.findById(own.getId()).orElseThrow().getAvailabilityQuantity())
                .isEqualTo(7);
    }

    @Test
    void anExistingUnavailableOptionStaysUnavailableWhenFieldIsOmitted() throws Exception {
        ownOption.setIsAvailable(false);
        actualOptions.saveAndFlush(ownOption);
        var dto = new ReqDishDTO();
        dto.setId(own.getId());
        dto.setMenuOptionGroups(
                List.of(
                        groupRequest(
                                ownGroup.getId(),
                                List.of(optionRequest(ownOption.getId(), null)))));
        service.updateDishWithMenuOptions(dto);
        assertThat(actualOptions.findById(ownOption.getId()).orElseThrow().getIsAvailable())
                .isFalse();
    }

    @Test
    void emptyGroupListDeletesOnlyTheOwnedTree() throws Exception {
        var dto = request();
        dto.setMenuOptionGroups(List.of());
        service.updateDishWithMenuOptions(dto);
        assertThat(actualGroups.findByDishId(own.getId())).isEmpty();
        assertThat(actualOptions.existsById(ownOption.getId())).isFalse();
        assertThat(actualOptions.existsById(foreignOption.getId())).isTrue();
        assertThat(dishes.findById(own.getId()).orElseThrow().getAvailabilityQuantity()).isZero();
    }

    @Test
    void omittedGroupsPreserveTheTree() throws Exception {
        var dto = request();
        service.updateDishWithMenuOptions(dto);
        assertThat(actualOptions.existsById(ownOption.getId())).isTrue();
        assertThat(actualGroups.existsById(ownGroup.getId())).isTrue();
    }

    @Test
    void foreignGroupIsRejectedWithoutChangingEitherTree() {
        var before = snapshot();
        var dto = request();
        dto.setMenuOptionGroups(List.of(groupRequest(foreignGroup.getId(), null)));
        assertThatThrownBy(() -> service.updateDishWithMenuOptions(dto))
                .isInstanceOf(IdInvalidException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void foreignOptionIsRejectedWithoutChangingEitherTree() {
        var before = snapshot();
        var dto = request();
        dto.setMenuOptionGroups(
                List.of(
                        groupRequest(
                                ownGroup.getId(),
                                List.of(optionRequest(foreignOption.getId(), true)))));
        assertThatThrownBy(() -> service.updateDishWithMenuOptions(dto))
                .isInstanceOf(IdInvalidException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void duplicateGroupIdIsRejectedBeforeAnyMutation() {
        var before = snapshot();
        var dto = request();
        var g = groupRequest(ownGroup.getId(), null);
        dto.setMenuOptionGroups(List.of(g, g));
        assertThatThrownBy(() -> service.updateDishWithMenuOptions(dto))
                .isInstanceOf(IdInvalidException.class);
        assertThat(snapshot()).isEqualTo(before);
    }
}
