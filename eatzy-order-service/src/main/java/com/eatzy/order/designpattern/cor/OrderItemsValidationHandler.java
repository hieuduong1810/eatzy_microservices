package com.eatzy.order.designpattern.cor;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.order.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.order.designpattern.context.OrderCreationContext;
import com.eatzy.order.domain.OrderItem;
import com.eatzy.order.domain.OrderItemOption;
import com.eatzy.order.dto.request.ReqOrderDTO;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class OrderItemsValidationHandler extends OrderValidationHandler {

    private final RestaurantServiceClient restaurantServiceClient;

    public OrderItemsValidationHandler(RestaurantServiceClient restaurantServiceClient) {
        this.restaurantServiceClient = restaurantServiceClient;
    }

    @Override
    public void handle(OrderCreationContext context) throws IdInvalidException {
        ReqOrderDTO reqOrderDTO = context.getReqOrderDTO();

        if (reqOrderDTO.getOrderItems() == null || reqOrderDTO.getOrderItems().isEmpty())
            throw new IdInvalidException("Order must contain at least one item");
        List<Map<String, Object>> requested = new ArrayList<>();
        for (var item : reqOrderDTO.getOrderItems()) {
            if (item.getDish() == null || item.getQuantity() == null || item.getQuantity() <= 0)
                throw new IdInvalidException("Invalid order item");
            List<Long> options = new ArrayList<>();
            if (item.getOrderItemOptions() != null)
                for (var option : item.getOrderItemOptions()) {
                    if (option.getMenuOption() == null || option.getMenuOption().getId() == null)
                        throw new IdInvalidException("Invalid menu option");
                    options.add(option.getMenuOption().getId());
                }
            requested.add(
                    Map.of(
                            "dishId",
                            item.getDish().getId(),
                            "quantity",
                            item.getQuantity(),
                            "menuOptionIds",
                            options));
        }
        Map<String, Object> quote =
                restaurantServiceClient.quote(
                        reqOrderDTO.getRestaurant().getId(), Map.of("items", requested));
        if (quote == null
                || !(quote.get("items") instanceof List<?> quoted)
                || quoted.size() != requested.size())
            throw new IllegalStateException("Invalid restaurant quote");
        List<OrderItem> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Object raw : quoted) {
            Map<?, ?> item = (Map<?, ?>) raw;
            BigDecimal price = new BigDecimal(item.get("price").toString());
            int quantity = ((Number) item.get("quantity")).intValue();
            OrderItem entity =
                    OrderItem.builder()
                            .dishId(((Number) item.get("dishId")).longValue())
                            .quantity(quantity)
                            .dishNameSnapshot(item.get("dishName").toString())
                            .unitPriceSnapshot(price)
                            .build();
            List<OrderItemOption> options = new ArrayList<>();
            for (Object rawOption : (List<?>) item.get("options")) {
                Map<?, ?> option = (Map<?, ?>) rawOption;
                BigDecimal adjustment = new BigDecimal(option.get("priceAdjustment").toString());
                options.add(
                        OrderItemOption.builder()
                                .orderItem(entity)
                                .menuOptionId(((Number) option.get("id")).longValue())
                                .optionName(option.get("name").toString())
                                .priceAtPurchase(adjustment)
                                .build());
                price = price.add(adjustment);
            }
            entity.setOrderItemOptions(options);
            entity.setPriceAtPurchase(price.multiply(BigDecimal.valueOf(quantity)));
            total = total.add(entity.getPriceAtPurchase());
            items.add(entity);
        }
        if (total.compareTo(new BigDecimal(quote.get("totalAmount").toString())) != 0)
            throw new IllegalStateException("Restaurant quote total mismatch");
        context.setSubtotal(total);
        context.setOrderItems(items);

        super.handle(context);
    }

    private BigDecimal getBigDecimalValue(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value == null) return null;
        if (value instanceof BigDecimal) return (BigDecimal) value;
        return new BigDecimal(value.toString());
    }

    private String getStringValue(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value != null ? value.toString() : null;
    }
}
