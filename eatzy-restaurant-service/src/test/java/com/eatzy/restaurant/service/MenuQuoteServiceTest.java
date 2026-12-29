package com.eatzy.restaurant.service;
import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.dto.req.MenuQuoteRequest;
import com.eatzy.restaurant.repository.*;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

class MenuQuoteServiceTest {
    RestaurantRepository restaurants=mock(RestaurantRepository.class);
    DishRepository dishes=mock(DishRepository.class);
    MenuOptionGroupRepository groups=mock(MenuOptionGroupRepository.class);
    MenuOptionRepository options=mock(MenuOptionRepository.class);
    com.eatzy.restaurant.ops.service.CookablePortions portions=mock(com.eatzy.restaurant.ops.service.CookablePortions.class);
    MenuQuoteService service=new MenuQuoteService(restaurants,dishes,groups,options,portions);
    Restaurant restaurant;Dish dish;MenuOptionGroup group;MenuOption option;
    @BeforeEach void setup() {
        restaurant=Restaurant.builder().id(1L).status("OPEN").build();
        dish=Dish.builder().id(2L).restaurant(restaurant).name("Test dish").price(new BigDecimal("10")).availabilityQuantity(5).build();
        group=MenuOptionGroup.builder().id(3L).dish(dish).minChoices(0).maxChoices(1).build();
        option=MenuOption.builder().id(4L).name("Extra").menuOptionGroup(group).isAvailable(true).priceAdjustment(new BigDecimal("2")).build();
        when(restaurants.findById(1L)).thenReturn(Optional.of(restaurant));when(dishes.findAllById(any())).thenReturn(List.of(dish));
        when(portions.cover(any())).thenReturn(true);
        when(options.findAllById(any())).thenReturn(List.of(option));when(groups.findByDishIdIn(any())).thenReturn(List.of(group));
    }
    MenuQuoteRequest request(List<Long> ids) {return new MenuQuoteRequest(List.of(new MenuQuoteRequest.Item(2L,2,ids)));}
    @Test void quoteUsesServerPricesAndBoundedBatchQueries() throws Exception {
        assertThat(service.quote(1L,request(List.of(4L))).totalAmount()).isEqualByComparingTo("24");
        verify(dishes,times(1)).findAllById(any());verify(options,times(1)).findAllById(any());verify(groups,times(1)).findByDishIdIn(any());
    }
    @Test void dishFromAnotherRestaurantIsRejected() {
        dish.setRestaurant(Restaurant.builder().id(99L).build());assertThatThrownBy(()->service.quote(1L,request(List.of()))).hasMessageContaining("belong");
    }
    @Test void optionFromAnotherDishIsRejected() {
        group.setDish(Dish.builder().id(99L).build());assertThatThrownBy(()->service.quote(1L,request(List.of(4L)))).hasMessageContaining("another dish");
    }
    @Test void unavailableAndDuplicateOptionsAreRejected() {
        option.setIsAvailable(false);assertThatThrownBy(()->service.quote(1L,request(List.of(4L)))).hasMessageContaining("unavailable");
        assertThatThrownBy(()->service.quote(1L,request(List.of(4L,4L)))).hasMessageContaining("duplicate");
    }
    @Test void requiredGroupMinimumIsEnforced() {
        group.setMinChoices(1);assertThatThrownBy(()->service.quote(1L,request(List.of()))).hasMessageContaining("minimum");
    }
    @Test void stockValidationAggregatesVariantsOfTheSameDish() {
        dish.setAvailabilityQuantity(3);var req=new MenuQuoteRequest(List.of(new MenuQuoteRequest.Item(2L,2,List.of()),new MenuQuoteRequest.Item(2L,2,List.of(4L))));
        assertThatThrownBy(()->service.quote(1L,req)).hasMessageContaining("unavailable");
    }
    @Test void anOrderThatTheIngredientsDoNotCoverIsRejected() {
        when(portions.cover(Map.of(2L,2))).thenReturn(false);
        assertThatThrownBy(()->service.quote(1L,request(List.of()))).hasMessageContaining("ingredients");
    }
    @Test void closedRestaurantAndNegativePricesAreRejected() {
        restaurant.setStatus("INACTIVE");assertThatThrownBy(()->service.quote(1L,request(List.of()))).hasMessageContaining("accepting");
        restaurant.setStatus("OPEN");dish.setPrice(new BigDecimal("-1"));assertThatThrownBy(()->service.quote(1L,request(List.of()))).hasMessageContaining("pricing");
    }
}
