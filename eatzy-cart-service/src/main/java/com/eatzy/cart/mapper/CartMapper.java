package com.eatzy.cart.mapper;

import com.eatzy.cart.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.cart.designpattern.decorator.BaseItemPrice;
import com.eatzy.cart.designpattern.decorator.ItemPriceCalculator;
import com.eatzy.cart.designpattern.decorator.MenuOptionDecorator;
import com.eatzy.cart.domain.Cart;
import com.eatzy.cart.domain.CartItem;
import com.eatzy.cart.domain.CartItemOption;
import com.eatzy.cart.dto.res.ResCartDTO;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
@Slf4j
public class CartMapper {
    public ResCartDTO convertQuotedCart(Cart cart, Map<String, Object> quote) {
        return convertQuotedCart(
                cart, quote, restaurantServiceClient.getRestaurantById(cart.getRestaurantId()));
    }

    public ResCartDTO convertQuotedCart(
            Cart cart, Map<String, Object> quote, Map<String, Object> restaurant) {
        var dto =
                ResCartDTO.builder()
                        .id(cart.getId())
                        .customer(ResCartDTO.Customer.builder().id(cart.getCustomerId()).build());
        dto.restaurant(
                ResCartDTO.Restaurant.builder()
                        .id(cart.getRestaurantId())
                        .name(getStringValue(restaurant, "name"))
                        .address(getStringValue(restaurant, "address"))
                        .imageUrl(getStringValue(restaurant, "avatarUrl"))
                        .status(getStringValue(restaurant, "status"))
                        .build());
        List<ResCartDTO.CartItem> items = new ArrayList<>();
        List<?> quoted = (List<?>) quote.get("items");
        for (int i = 0; i < cart.getCartItems().size(); i++) {
            CartItem item = cart.getCartItems().get(i);
            Map<String, Object> q = (Map<String, Object>) quoted.get(i);
            BigDecimal unit = getBigDecimalValue(q, "price");
            List<ResCartDTO.CartItem.CartItemOption> options = new ArrayList<>();
            for (Object raw : (List<?>) q.get("options")) {
                Map<String, Object> option = (Map<String, Object>) raw;
                BigDecimal adjustment = getBigDecimalValue(option, "priceAdjustment");
                unit = unit.add(adjustment);
                Long id = ((Number) option.get("id")).longValue();
                Long rowId =
                        item.getCartItemOptions().stream()
                                .filter(o -> id.equals(o.getMenuOptionId()))
                                .map(CartItemOption::getId)
                                .findFirst()
                                .orElse(null);
                options.add(
                        ResCartDTO.CartItem.CartItemOption.builder()
                                .id(rowId)
                                .menuOption(
                                        ResCartDTO.CartItem.CartItemOption.MenuOption.builder()
                                                .id(id)
                                                .name(getStringValue(option, "name"))
                                                .priceAdjustment(adjustment)
                                                .build())
                                .build());
            }
            items.add(
                    ResCartDTO.CartItem.builder()
                            .id(item.getId())
                            .quantity(item.getQuantity())
                            .dish(
                                    ResCartDTO.CartItem.Dish.builder()
                                            .id(item.getDishId())
                                            .name(getStringValue(q, "dishName"))
                                            .price(getBigDecimalValue(q, "price"))
                                            .image(getStringValue(q, "imageUrl"))
                                            .build())
                            .cartItemOptions(options)
                            .totalPrice(unit.multiply(BigDecimal.valueOf(item.getQuantity())))
                            .build());
        }
        return dto.cartItems(items).cartTotal(getBigDecimalValue(quote, "totalAmount")).build();
    }

    private final RestaurantServiceClient restaurantServiceClient;

    private final com.eatzy.cart.service.CartDisplayLoader catalog;

    public ResCartDTO convertToResCartDTO(Cart cart) {
        return cart == null ? null : convertBatch(List.of(cart)).get(0);
    }

    public List<ResCartDTO> convertBatch(List<Cart> carts) {
        if (carts.isEmpty()) return List.of();
        var restaurants = new java.util.LinkedHashSet<Long>();
        var dishes = new java.util.LinkedHashSet<Long>();
        var options = new java.util.LinkedHashSet<Long>();
        for (var cart : carts) {
            restaurants.add(cart.getRestaurantId());
            for (var item : cart.getCartItems()) {
                dishes.add(item.getDishId());
                for (var option : item.getCartItemOptions()) options.add(option.getMenuOptionId());
            }
        }
        var data =
                catalog.load(
                        new com.eatzy.common.dto.CartCatalogBatch.Request(
                                List.copyOf(restaurants),
                                List.copyOf(dishes),
                                List.copyOf(options)));
        var stores =
                index(
                        data.restaurants(),
                        com.eatzy.common.dto.CartCatalogBatch.Restaurant::id,
                        restaurants);
        var menu = index(data.dishes(), com.eatzy.common.dto.CartCatalogBatch.Dish::id, dishes);
        var selections =
                index(data.options(), com.eatzy.common.dto.CartCatalogBatch.Option::id, options);
        var result = new ArrayList<ResCartDTO>();
        for (var cart : carts) {
            var restaurant = stores.get(cart.getRestaurantId());
            if (restaurant == null) throw unavailable();
            var rows = new ArrayList<ResCartDTO.CartItem>();
            BigDecimal total = BigDecimal.ZERO;
            for (var item : cart.getCartItems()) {
                var dish = menu.get(item.getDishId());
                if (dish == null
                        || !java.util.Objects.equals(dish.restaurantId(), cart.getRestaurantId())
                        || dish.price() == null
                        || dish.price().signum() < 0
                        || item.getQuantity() == null
                        || item.getQuantity() < 1
                        || item.getQuantity() > 100) throw unavailable();
                ItemPriceCalculator price =
                        new BaseItemPrice(
                                com.eatzy.cart.service.CartQuoteValidation.money(dish.price()));
                var selected = new ArrayList<ResCartDTO.CartItem.CartItemOption>();
                for (var option : item.getCartItemOptions()) {
                    var live = selections.get(option.getMenuOptionId());
                    if (live == null
                            || !java.util.Objects.equals(live.dishId(), dish.id())
                            || live.priceAdjustment() == null
                            || live.priceAdjustment().signum() < 0) throw unavailable();
                    price =
                            new MenuOptionDecorator(
                                    price,
                                    com.eatzy.cart.service.CartQuoteValidation.money(
                                            live.priceAdjustment()));
                    selected.add(
                            ResCartDTO.CartItem.CartItemOption.builder()
                                    .id(option.getId())
                                    .menuOption(
                                            ResCartDTO.CartItem.CartItemOption.MenuOption.builder()
                                                    .id(live.id())
                                                    .name(live.name())
                                                    .priceAdjustment(live.priceAdjustment())
                                                    .build())
                                    .build());
                }
                BigDecimal rowTotal =
                        price.calculatePrice().multiply(BigDecimal.valueOf(item.getQuantity()));
                total = total.add(rowTotal);
                rows.add(
                        ResCartDTO.CartItem.builder()
                                .id(item.getId())
                                .quantity(item.getQuantity())
                                .dish(
                                        ResCartDTO.CartItem.Dish.builder()
                                                .id(dish.id())
                                                .name(dish.name())
                                                .price(dish.price())
                                                .image(dish.imageUrl())
                                                .build())
                                .cartItemOptions(selected)
                                .totalPrice(rowTotal)
                                .build());
            }
            result.add(
                    ResCartDTO.builder()
                            .id(cart.getId())
                            .customer(
                                    ResCartDTO.Customer.builder()
                                            .id(cart.getCustomerId())
                                            .name("Customer_" + cart.getCustomerId())
                                            .build())
                            .restaurant(
                                    ResCartDTO.Restaurant.builder()
                                            .id(restaurant.id())
                                            .name(restaurant.name())
                                            .address(restaurant.address())
                                            .imageUrl(restaurant.imageUrl())
                                            .status(restaurant.status())
                                            .build())
                            .cartItems(rows)
                            .cartTotal(total)
                            .build());
        }
        return result;
    }

    private static <T> java.util.Map<Long, T> index(
            List<T> rows, java.util.function.Function<T, Long> key, java.util.Set<Long> requested) {
        if (rows == null) throw unavailable();
        var result = new java.util.HashMap<Long, T>();
        for (T row : rows) {
            if (row == null
                    || !requested.contains(key.apply(row))
                    || result.putIfAbsent(key.apply(row), row) != null) throw unavailable();
        }
        return result;
    }

    private static org.springframework.web.server.ResponseStatusException unavailable() {
        return new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "Cart catalog is unavailable; retry shortly");
    }

    private String getStringValue(Map<String, Object> map, String key) {
        Object val = map == null ? null : map.get(key);
        return val != null ? String.valueOf(val) : null;
    }

    private BigDecimal getBigDecimalValue(Map<String, Object> map, String key) {
        Object val = map == null ? null : map.get(key);
        if (val == null) return BigDecimal.ZERO;
        try {
            return new BigDecimal(String.valueOf(val));
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }
}
