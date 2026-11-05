package com.eatzy.cart.service;

import com.eatzy.cart.domain.*;
import com.eatzy.cart.dto.req.ReqCartDTO;
import com.eatzy.cart.kafka.CartEventProducer;
import com.eatzy.cart.repository.CartRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** SQL replacement and scoring intent commit together; no display/quote network calls. */
@Service
@RequiredArgsConstructor
public class CartWriteCommands {
    private final CartRepository carts;
    private final CartEventProducer events;

    @Transactional(rollbackFor = Exception.class)
    public Cart replace(
            Long customerId, Long restaurantId, ReqCartDTO request, List<Long> typeIds) {
        var cart = carts.findByCustomerIdAndRestaurantId(customerId, restaurantId).orElse(null);
        if (request.getCartItems() == null || request.getCartItems().isEmpty()) {
            if (cart != null) carts.delete(cart);
            return null;
        }
        if (cart == null)
            cart = Cart.builder().customerId(customerId).restaurantId(restaurantId).build();
        else cart.getCartItems().clear();
        for (var requested : request.getCartItems()) {
            var item =
                    CartItem.builder()
                            .cart(cart)
                            .dishId(requested.getDish().getId())
                            .quantity(requested.getQuantity())
                            .build();
            if (requested.getCartItemOptions() != null)
                for (var selected : requested.getCartItemOptions()) {
                    item.getCartItemOptions()
                            .add(
                                    CartItemOption.builder()
                                            .cartItem(item)
                                            .menuOptionId(selected.getMenuOption().getId())
                                            .build());
                }
            cart.getCartItems().add(item);
        }
        cart = carts.saveAndFlush(cart);
        events.publishItemAddedEvent(customerId, restaurantId, typeIds);
        return cart;
    }
}
