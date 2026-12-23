package com.eatzy.cart.service;

import com.eatzy.cart.dto.req.ReqCartDTO;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;

/** Validate the complete remote quote before replacing SQL rows. */
public final class CartQuoteValidation {
    private CartQuoteValidation() {}

    static void requireComplete(ReqCartDTO request, Map<String, Object> quote) {
        try {
            if (quote == null
                    || !(quote.get("items") instanceof List<?> items)
                    || items.size() != request.getCartItems().size())
                throw new IllegalArgumentException();
            BigDecimal total = BigDecimal.ZERO;
            for (int i = 0; i < items.size(); i++) {
                if (!(items.get(i) instanceof Map<?, ?> row)) throw new IllegalArgumentException();
                var item = request.getCartItems().get(i);
                if (!id(row.get("dishId")).equals(item.getDish().getId())
                        || number(row.get("quantity")).intValueExact() != item.getQuantity())
                    throw new IllegalArgumentException();
                BigDecimal unit = money(row.get("price"));
                if (!(row.get("options") instanceof List<?> options))
                    throw new IllegalArgumentException();
                var expected = new HashSet<Long>();
                if (item.getCartItemOptions() != null)
                    for (var option : item.getCartItemOptions())
                        expected.add(option.getMenuOption().getId());
                var actual = new HashSet<Long>();
                for (Object raw : options) {
                    if (!(raw instanceof Map<?, ?> option) || !actual.add(id(option.get("id"))))
                        throw new IllegalArgumentException();
                    unit = unit.add(money(option.get("priceAdjustment")));
                }
                if (!actual.equals(expected)) throw new IllegalArgumentException();
                total = total.add(unit.multiply(BigDecimal.valueOf(item.getQuantity())));
            }
            if (total.compareTo(money(quote.get("totalAmount"))) != 0)
                throw new IllegalArgumentException();
        } catch (RuntimeException invalid) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Restaurant quote is incomplete; retry shortly");
        }
    }

    private static BigDecimal number(Object value) {
        if (value == null || value.toString().length() > 64) throw new IllegalArgumentException();
        var n = new BigDecimal(value.toString());
        if (n.precision() > 18 || n.scale() < -8 || n.scale() > 8)
            throw new IllegalArgumentException();
        return n;
    }

    private static Long id(Object value) {
        long id = number(value).longValueExact();
        if (id <= 0) throw new IllegalArgumentException();
        return id;
    }

    public static BigDecimal money(Object value) {
        try {
            var amount = number(value);
            if (amount.signum() < 0
                    || amount.compareTo(new BigDecimal("99999999.99")) > 0
                    || amount.stripTrailingZeros().scale() > 2)
                throw new IllegalArgumentException();
            return amount;
        } catch (RuntimeException invalid) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Restaurant price is unavailable; retry shortly");
        }
    }
}
