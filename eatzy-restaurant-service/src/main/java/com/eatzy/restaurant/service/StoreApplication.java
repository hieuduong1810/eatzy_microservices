package com.eatzy.restaurant.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.restaurant.domain.Restaurant;

import java.math.BigDecimal;

/** What somebody has to say about their store before an administrator looks at it. */
final class StoreApplication {
    private static final int MAX_TEXT = 255;

    private StoreApplication() {}

    static void check(Restaurant store) throws IdInvalidException {
        store.setName(text(store.getName(), 2, 120, "Enter the name of the store"));
        store.setAddress(text(store.getAddress(), 5, MAX_TEXT, "Enter the full address of the store"));
        store.setContactPhone(text(store.getContactPhone(), 1, 25, "Enter the phone number of the store"));
        String digits = store.getContactPhone().replaceAll("\\D", "");
        if (!store.getContactPhone().matches("\\+?[\\d ().-]+") || digits.length() < 8 || digits.length() > 15)
            throw new IdInvalidException("Enter a valid phone number");
        if (store.getDescription() != null && store.getDescription().strip().length() > MAX_TEXT)
            throw new IdInvalidException("The introduction of the store is too long");
        if (isOutside(store.getLatitude(), 90) || isOutside(store.getLongitude(), 180))
            throw new IdInvalidException("Choose the place of the store on the map");
    }

    private static boolean isOutside(BigDecimal degrees, int most) {
        return degrees == null || degrees.abs().compareTo(BigDecimal.valueOf(most)) > 0;
    }

    private static String text(String value, int least, int most, String message) throws IdInvalidException {
        String text = value == null ? "" : value.strip();
        if (text.length() < least || text.length() > most) throw new IdInvalidException(message);
        return text;
    }
}
