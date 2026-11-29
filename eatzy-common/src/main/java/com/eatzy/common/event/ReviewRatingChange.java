package com.eatzy.common.event;

import java.math.BigDecimal;
import java.util.Map;

/** A versioned snapshot of one review, including a deletion tombstone. */
public record ReviewRatingChange(long reviewId, String target, long targetId, long revision,
                                 Integer rating, boolean deleted) {
    public ReviewRatingChange {
        if (reviewId < 1 || targetId < 1 || revision < 0
                || !("restaurant".equals(target) || "driver".equals(target))
                || (!deleted && (rating == null || rating < 1 || rating > 5))
                || (deleted && rating != null))
            throw new IllegalArgumentException("Invalid review rating snapshot");
    }

    public static ReviewRatingChange from(Map<String, Object> data) {
        if (data == null || !(data.get("deleted") instanceof Boolean deleted))
            throw new IllegalArgumentException("Review deletion flag required");
        return new ReviewRatingChange(number(data.get("reviewId")), (String) data.get("target"),
                number(data.get("targetId")), number(data.get("revision")),
                data.get("rating") == null ? null : Math.toIntExact(number(data.get("rating"))), deleted);
    }

    private static long number(Object value) {
        if (!(value instanceof Number)) throw new IllegalArgumentException("Numeric review field required");
        try { return new BigDecimal(value.toString()).longValueExact(); }
        catch (ArithmeticException | NumberFormatException failure) {
            throw new IllegalArgumentException("Integer review field required", failure);
        }
    }
}
