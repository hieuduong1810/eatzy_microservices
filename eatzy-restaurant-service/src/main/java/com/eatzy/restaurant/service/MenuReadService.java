package com.eatzy.restaurant.service;

import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.dto.res.*;
import com.eatzy.restaurant.repository.*;
import com.github.benmanes.caffeine.cache.*;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Public display snapshot only. Checkout quotes and stock reservations always read authoritative
 * rows.
 */
@Service
public class MenuReadService {
    private final RestaurantRepository restaurants;
    private final DishCategoryRepository categories;
    private final DishRepository dishes;
    private final MenuOptionGroupRepository groups;
    private final MenuOptionRepository options;
    private final com.eatzy.restaurant.ops.service.CookablePortions portions;
    private final TransactionTemplate tx;
    private final Cache<Long, ResRestaurantMenuDTO> cache =
            Caffeine.newBuilder()
                    .maximumWeight(16 * 1024 * 1024)
                    .weigher((Long id, ResRestaurantMenuDTO menu) -> weight(menu))
                    .expireAfterWrite(Duration.ofSeconds(2))
                    .build();

    public MenuReadService(
            RestaurantRepository restaurants,
            DishCategoryRepository categories,
            DishRepository dishes,
            MenuOptionGroupRepository groups,
            MenuOptionRepository options,
            com.eatzy.restaurant.ops.service.CookablePortions portions,
            PlatformTransactionManager manager) {
        this.portions = portions;
        this.restaurants = restaurants;
        this.categories = categories;
        this.dishes = dishes;
        this.groups = groups;
        this.options = options;
        tx = new TransactionTemplate(manager);
        tx.setReadOnly(true);
    }

    public ResRestaurantMenuDTO menu(Long id) {
        return cache.get(id, key -> tx.execute(status -> load(key)));
    }

    private ResRestaurantMenuDTO load(Long id) {
        Restaurant restaurant =
                restaurants
                        .findById(id)
                        .orElseThrow(
                                () ->
                                        new ResponseStatusException(
                                                HttpStatus.NOT_FOUND, "Restaurant not found"));
        var categoryRows =
                categories.findByRestaurantIdOrderByDisplayOrderAsc(id, PageRequest.of(0, 1001));
        var dishRows = dishes.findByRestaurantId(id, PageRequest.of(0, 1001, Sort.by("id")));
        bounded(categoryRows, 1000);
        bounded(dishRows, 1000);
        var groupRows =
                dishRows.isEmpty()
                        ? List.<MenuOptionGroup>of()
                        : groups.findByDishIdIn(
                                dishRows.stream().map(Dish::getId).toList(),
                                PageRequest.of(0, 5001, Sort.by("id")));
        bounded(groupRows, 5000);
        var optionRows =
                groupRows.isEmpty()
                        ? List.<MenuOption>of()
                        : options.findByMenuOptionGroupIdIn(
                                groupRows.stream().map(MenuOptionGroup::getId).toList(),
                                PageRequest.of(0, 10001, Sort.by("id")));
        bounded(optionRows, 10000);
        var byGroup =
                optionRows.stream()
                        .collect(Collectors.groupingBy(o -> o.getMenuOptionGroup().getId()));
        var byDish = groupRows.stream().collect(Collectors.groupingBy(g -> g.getDish().getId()));
        var cookable = portions.of(dishRows.stream().map(Dish::getId).toList());
        Map<Long, List<ResDishDTO>> byCategory = new HashMap<>();
        List<ResDishDTO> uncategorized = new ArrayList<>();
        for (var dish : dishRows) {
            List<ResMenuOptionGroupDTO> menuGroups =
                    byDish.getOrDefault(dish.getId(), List.of()).stream()
                            .map(
                                    g ->
                                            new ResMenuOptionGroupDTO(
                                                    g.getId(),
                                                    g.getGroupName(),
                                                    g.getMinChoices(),
                                                    g.getMaxChoices(),
                                                    byGroup
                                                            .getOrDefault(g.getId(), List.of())
                                                            .stream()
                                                            .map(
                                                                    o ->
                                                                            new ResMenuOptionDTO(
                                                                                    o.getId(),
                                                                                    o.getName(),
                                                                                    o
                                                                                            .getPriceAdjustment(),
                                                                                    Boolean.TRUE
                                                                                            .equals(
                                                                                                    o
                                                                                                            .getIsAvailable())))
                                                            .toList()))
                            .toList();
            var dto =
                    new ResDishDTO(
                            dish.getId(),
                            dish.getName(),
                            dish.getDescription(),
                            dish.getPrice(),
                            // What a customer can order: never more than the ingredients allow
                            Math.min(
                                    dish.getAvailabilityQuantity(),
                                    cookable.getOrDefault(dish.getId(), Integer.MAX_VALUE)),
                            dish.getImageUrl(),
                            menuGroups.size(),
                            menuGroups,
                            cookable.get(dish.getId()));
            if (dish.getCategory() == null) uncategorized.add(dto);
            else
                byCategory
                        .computeIfAbsent(dish.getCategory().getId(), ignored -> new ArrayList<>())
                        .add(dto);
        }
        List<ResDishCategoryDTO> result = new ArrayList<>();
        for (var category : categoryRows)
            result.add(
                    new ResDishCategoryDTO(
                            category.getId(),
                            category.getName(),
                            byCategory.getOrDefault(category.getId(), List.of())));
        if (!uncategorized.isEmpty())
            result.add(new ResDishCategoryDTO(null, "Uncategorized", uncategorized));
        return new ResRestaurantMenuDTO(id, restaurant.getName(), result);
    }

    private void bounded(List<?> rows, int maximum) {
        if (rows.size() > maximum)
            throw new ResponseStatusException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "Menu exceeds display limits; paginate or reduce catalog size");
    }

    private static int weight(ResRestaurantMenuDTO menu) {
        int result = 256 + text(menu.getName());
        for (var category : menu.getDishes()) {
            result += 128 + text(category.getName());
            for (var dish : category.getDishes()) {
                result +=
                        256
                                + text(dish.getName())
                                + text(dish.getDescription())
                                + text(dish.getImageUrl());
                for (var group : dish.getMenuOptionGroups()) {
                    result += 128 + text(group.getName());
                    for (var option : group.getMenuOptions())
                        result += 128 + text(option.getName());
                }
            }
        }
        return result;
    }

    private static int text(String value) {
        return value == null ? 0 : value.length() * 2;
    }
}
