package com.eatzy.restaurant.controller;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.turkraft.springfilter.boot.Filter;

import com.eatzy.restaurant.domain.Dish;
import com.eatzy.restaurant.dto.req.ReqDishDTO;
import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.restaurant.dto.res.ResDishDTO;
import com.eatzy.restaurant.service.DishService;
import com.eatzy.restaurant.mapper.DishMapper;
import com.eatzy.restaurant.ops.service.CookablePortions;
import com.eatzy.common.annotation.ApiMessage;
import com.eatzy.common.exception.IdInvalidException;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1")
public class DishController {
    private final DishService dishService;
    private final DishMapper dishMapper;
    private final CookablePortions cookablePortions;

    public DishController(DishService dishService, DishMapper dishMapper, CookablePortions cookablePortions) {
        this.dishService = dishService;
        this.dishMapper = dishMapper;
        this.cookablePortions = cookablePortions;
    }

    /** The owner sees the number they set; everybody else what can be ordered with the ingredients left. */
    private List<ResDishDTO> view(List<Dish> dishes) {
        Map<Long, Integer> cookable = cookablePortions.of(dishes.stream().map(Dish::getId).toList());
        return dishes.stream().map(dish -> {
            ResDishDTO dto = dishMapper.convertToResDishDTO(dish);
            Integer portions = cookable.get(dish.getId());
            dto.setCookableQuantity(portions);
            if (portions != null && !dishService.mayChange(dish))
                dto.setAvailabilityQuantity(Math.min(dto.getAvailabilityQuantity(), portions));
            return dto;
        }).collect(Collectors.toList());
    }

    @PostMapping("/dishes")
    @ApiMessage("Create dish with menu options")
    public ResponseEntity<ResDishDTO> createDish(@RequestBody ReqDishDTO dto) throws IdInvalidException {
        Dish createdDish = dishService.createDishWithMenuOptions(dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(view(List.of(createdDish)).get(0));
    }

    @PutMapping("/dishes")
    @ApiMessage("Update dish with menu options")
    public ResponseEntity<ResDishDTO> updateDish(@RequestBody ReqDishDTO dto) throws IdInvalidException {
        Dish updatedDish = dishService.updateDishWithMenuOptions(dto);
        return ResponseEntity.ok(view(List.of(updatedDish)).get(0));
    }

    public record Availability(int quantity) {}

    @PutMapping("/dishes/{id}/availability")
    @ApiMessage("Set how many portions are left")
    public ResponseEntity<ResDishDTO> setAvailability(@PathVariable("id") Long id, @RequestBody Availability body)
            throws IdInvalidException {
        return ResponseEntity.ok(view(List.of(dishService.setAvailability(id, body.quantity()))).get(0));
    }

    @GetMapping("/dishes")
    @ApiMessage("Get all dishes")
    public ResponseEntity<ResultPaginationDTO> getAllDishes(
            @Filter Specification<Dish> spec, Pageable pageable) {
        ResultPaginationDTO result = dishService.getAllDishes(spec, pageable);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/dishes/{id}")
    @ApiMessage("Get dish by id")
    public ResponseEntity<ResDishDTO> getDishById(@PathVariable("id") Long id) throws IdInvalidException {
        Dish dish = dishService.getDishById(id);
        if (dish == null) {
            throw new IdInvalidException("Dish not found with id: " + id);
        }
        return ResponseEntity.ok(view(List.of(dish)).get(0));
    }

    @GetMapping("/dishes/restaurant/{restaurantId}")
    @ApiMessage("Get dishes by restaurant id")
    public ResponseEntity<List<ResDishDTO>> getDishesByRestaurantId(@PathVariable("restaurantId") Long restaurantId) {
        List<Dish> dishes = dishService.getDishesByRestaurantId(restaurantId);
        return ResponseEntity.ok(view(dishes));
    }

    @GetMapping("/dishes/category/{categoryId}")
    @ApiMessage("Get dishes by category id")
    public ResponseEntity<List<ResDishDTO>> getDishesByCategoryId(@PathVariable("categoryId") Long categoryId) {
        List<Dish> dishes = dishService.getDishesByCategoryId(categoryId);
        return ResponseEntity.ok(view(dishes));
    }

    @DeleteMapping("/dishes/{id}")
    @ApiMessage("Delete dish by id")
    public ResponseEntity<Void> deleteDish(@PathVariable("id") Long id) throws IdInvalidException {
        dishService.deleteDish(id);
        return ResponseEntity.ok().body(null);
    }
}
