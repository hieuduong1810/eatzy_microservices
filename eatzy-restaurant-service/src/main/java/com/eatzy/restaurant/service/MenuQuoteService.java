package com.eatzy.restaurant.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.dto.req.MenuQuoteRequest;
import com.eatzy.restaurant.dto.res.MenuQuoteResponse;
import com.eatzy.restaurant.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** A bounded, authoritative price/membership check; this does not reserve stock. */
@Service
public class MenuQuoteService {
    private final RestaurantRepository restaurants;
    private final DishRepository dishes;
    private final MenuOptionGroupRepository groups;
    private final MenuOptionRepository options;
    private final com.eatzy.restaurant.ops.service.CookablePortions portions;

    public MenuQuoteService(RestaurantRepository restaurants, DishRepository dishes,
                            MenuOptionGroupRepository groups, MenuOptionRepository options,
                            com.eatzy.restaurant.ops.service.CookablePortions portions) {
        this.portions = portions;
        this.restaurants = restaurants;
        this.dishes = dishes;
        this.groups = groups;
        this.options = options;
    }

    @Transactional(readOnly = true)
    public MenuQuoteResponse quote(Long restaurantId, MenuQuoteRequest request) throws IdInvalidException {
        if (request == null || request.items() == null || request.items().isEmpty() || request.items().size() > 100)
            throw new IdInvalidException("A quote requires 1 to 100 items");
        Restaurant restaurant = restaurants.findById(restaurantId)
                .orElseThrow(() -> new IdInvalidException("Restaurant not found"));
        if (!Set.of("ACTIVE", "OPEN").contains(Objects.toString(restaurant.getStatus(), "")))
            throw new IdInvalidException("Restaurant is not accepting orders");

        Set<Long> dishIds = new HashSet<>();
        Set<Long> optionIds = new HashSet<>();
        Map<Long, Integer> requiredQuantities = new HashMap<>();
        for (var item : request.items()) {
            if (item == null || item.dishId() == null || item.dishId() <= 0 || item.quantity() == null
                    || item.quantity() < 1 || item.quantity() > 100)
                throw new IdInvalidException("Each item requires a valid dish and quantity from 1 to 100");
            dishIds.add(item.dishId());
            requiredQuantities.merge(item.dishId(), item.quantity(), Integer::sum);
            List<Long> ids = item.menuOptionIds() == null ? List.of() : item.menuOptionIds();
            if (ids.size() > 30 || ids.stream().anyMatch(id -> id == null || id <= 0)
                    || new HashSet<>(ids).size() != ids.size())
                throw new IdInvalidException("Invalid or duplicate menu options");
            optionIds.addAll(ids);
        }
        Map<Long, Dish> dishMap = dishes.findAllById(dishIds).stream()
                .collect(Collectors.toMap(Dish::getId, Function.identity()));
        Map<Long, MenuOption> optionMap = options.findAllById(optionIds).stream()
                .collect(Collectors.toMap(MenuOption::getId, Function.identity()));
        Map<Long, List<MenuOptionGroup>> groupMap = groups.findByDishIdIn(dishIds).stream()
                .collect(Collectors.groupingBy(group -> group.getDish().getId()));

        List<MenuQuoteResponse.Item> result = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (var item : request.items()) {
            Dish dish = dishMap.get(item.dishId());
            if (dish == null || dish.getRestaurant() == null || !restaurantId.equals(dish.getRestaurant().getId()))
                throw new IdInvalidException("Dish does not belong to the restaurant");
            if (dish.getPrice() == null || dish.getPrice().signum() < 0
                    || dish.getAvailabilityQuantity() < requiredQuantities.get(dish.getId()))
                throw new IdInvalidException("Dish is unavailable or has invalid pricing");
            Map<Long, Long> selections = new HashMap<>();
            List<MenuQuoteResponse.Option> selected = new ArrayList<>();
            BigDecimal unitPrice = dish.getPrice();
            for (Long id : item.menuOptionIds() == null ? List.<Long>of() : item.menuOptionIds()) {
                MenuOption option = optionMap.get(id);
                if (option == null || option.getMenuOptionGroup() == null
                        || !dish.getId().equals(option.getMenuOptionGroup().getDish().getId())
                        || !Boolean.TRUE.equals(option.getIsAvailable())
                        || option.getPriceAdjustment() == null || option.getPriceAdjustment().signum() < 0)
                    throw new IdInvalidException("Menu option is unavailable or belongs to another dish");
                selections.merge(option.getMenuOptionGroup().getId(), 1L, Long::sum);
                selected.add(new MenuQuoteResponse.Option(id, option.getName(), option.getPriceAdjustment()));
                unitPrice = unitPrice.add(option.getPriceAdjustment());
            }
            for (var group : groupMap.getOrDefault(dish.getId(), List.of())) {
                long count = selections.getOrDefault(group.getId(), 0L);
                int min = group.getMinChoices() == null ? 0 : group.getMinChoices();
                int max = group.getMaxChoices() == null ? 30 : group.getMaxChoices();
                if (min < 0 || max < min || count < min || count > max)
                    throw new IdInvalidException("Menu option selections violate group minimum/maximum");
            }
            total = total.add(unitPrice.multiply(BigDecimal.valueOf(item.quantity())));
            result.add(new MenuQuoteResponse.Item(dish.getId(), dish.getName(), dish.getPrice(), item.quantity(),
                    dish.getImageUrl(), selected));
        }
        if (!portions.cover(requiredQuantities))
            throw new IdInvalidException("Not enough ingredients left to cook this order");
        return new MenuQuoteResponse(result, total);
    }
}
