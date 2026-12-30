package com.eatzy.restaurant.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.function.Predicate;

/** The address of a store's page. Customers open a store by it, so none may be without. */
final class StoreSlug {
    /** Leaves room for a number in the column. */
    private static final int MAX = 200;

    private StoreSlug() {}

    /** From the name, without accents, and with a number behind it when another store has it already. */
    static String of(String name, Predicate<String> isTaken) {
        String plain =
                Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFD)
                        .replaceAll("\\p{M}+", "")
                        .toLowerCase(Locale.ROOT)
                        .replace('đ', 'd')
                        .replaceAll("[^a-z0-9]+", "-")
                        .replaceAll("^-+|-+$", "");
        String base = plain.isEmpty() ? "store" : plain.substring(0, Math.min(MAX, plain.length()));
        String slug = base;
        for (int next = 2; isTaken.test(slug); next++) slug = base + "-" + next;
        return slug;
    }
}
