package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.common.config.FormatRestResponse;
import com.eatzy.common.exception.GlobalException;
import com.eatzy.restaurant.controller.DishController;
import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.dto.req.ReqDishDTO;
import com.eatzy.restaurant.mapper.DishMapper;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;

class DishWireContractTest {
    final DishService service = mock(DishService.class);
    MockMvc mvc;

    @BeforeEach
    void setup() {
        var option =
                MenuOption.builder()
                        .id(8L)
                        .name("Regular")
                        .priceAdjustment(BigDecimal.ZERO)
                        .isAvailable(false)
                        .build();
        var group =
                MenuOptionGroup.builder()
                        .id(3L)
                        .groupName("Size")
                        .minChoices(0)
                        .maxChoices(1)
                        .menuOptions(List.of(option))
                        .build();
        var dish =
                Dish.builder()
                        .id(7L)
                        .name("Dish")
                        .price(BigDecimal.TEN)
                        .availabilityQuantity(7)
                        .menuOptionGroups(List.of(group))
                        .build();
        when(service.getDishById(7L)).thenReturn(dish);
        mvc =
                MockMvcBuilders.standaloneSetup(new DishController(service, new DishMapper(), mock(com.eatzy.restaurant.ops.service.CookablePortions.class)))
                        .setMessageConverters(
                                new org.springframework.http.converter.json
                                        .MappingJackson2HttpMessageConverter(
                                        new ObjectMapper().findAndRegisterModules()))
                        .setControllerAdvice(new GlobalException(), new FormatRestResponse())
                        .build();
    }

    @Test
    void actualReadDtoUsesNameChoiceLimitsAndAvailableBoolean() throws Exception {
        mvc.perform(get("/api/v1/dishes/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.menuOptionGroups[0].name").value("Size"))
                .andExpect(jsonPath("$.data.menuOptionGroups[0].minChoices").value(0))
                .andExpect(jsonPath("$.data.menuOptionGroups[0].maxChoices").value(1))
                .andExpect(
                        jsonPath("$.data.menuOptionGroups[0].menuOptions[0].priceAdjustment")
                                .value(0))
                .andExpect(
                        jsonPath("$.data.menuOptionGroups[0].menuOptions[0].available")
                                .value(false))
                .andExpect(
                        jsonPath("$.data.menuOptionGroups[0].menuOptions[0].isAvailable")
                                .doesNotExist());
    }

    @Test
    void writeDtoBindsGroupNameAndIsAvailableIncludingExplicitZeroAndFalse() throws Exception {
        var response = service.getDishById(7L);
        when(service.updateDishWithMenuOptions(any())).thenReturn(response);
        mvc.perform(
                        put("/api/v1/dishes")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                {"id":7,"availabilityQuantity":0,"menuOptionGroups":[{"id":3,"groupName":"Size","minChoices":0,"maxChoices":1,"menuOptions":[{"id":8,"name":"Regular","priceAdjustment":0,"isAvailable":false}]}]}
                """))
                .andExpect(status().isOk());
        var request = ArgumentCaptor.forClass(ReqDishDTO.class);
        verify(service).updateDishWithMenuOptions(request.capture());
        assertThat(request.getValue().getAvailabilityQuantity()).isZero();
        var group = request.getValue().getMenuOptionGroups().get(0);
        assertThat(group.getGroupName()).isEqualTo("Size");
        assertThat(group.getMenuOptions().get(0).getIsAvailable()).isFalse();
    }
}
