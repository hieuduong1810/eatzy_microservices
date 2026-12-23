package com.eatzy.restaurant.service;

import java.math.BigDecimal;

/** Input limits shared by the catalog write paths and their DECIMAL(10,2)/VARCHAR(255) storage. */
final class CatalogValidation {
    private CatalogValidation() {}

    static void name(String value, boolean required) {
        if (value == null && !required) return;
        if (value == null || value.isBlank() || value.codePointCount(0, value.length()) > 255)
            throw new IllegalArgumentException("Name must contain 1 to 255 characters");
    }

    static BigDecimal money(BigDecimal value, boolean required) {
        if (value == null) {
            if (required) throw new IllegalArgumentException("Price is required");
            return null;
        }
        if (value.signum() != 0 && (long) value.precision() - value.scale() > 8)
            throw new IllegalArgumentException("Price exceeds DECIMAL(10,2)");
        var exact = value.stripTrailingZeros();
        if (value.signum() < 0 || exact.scale() > 2 || (long) exact.precision() - exact.scale() > 8)
            throw new IllegalArgumentException(
                    "Price must fit a nonnegative DECIMAL(10,2) without rounding");
        // Canonicalize exact values, including zero with an extreme exponent, before JDBC
        // can expand their original scale into a very large decimal string.
        return exact;
    }
}
