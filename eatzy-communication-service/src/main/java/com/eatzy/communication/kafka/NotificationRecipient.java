package com.eatzy.communication.kafka;

import com.eatzy.communication.designpattern.adapter.AuthServiceClient;
import java.math.BigDecimal;

/** Email is a delivery address; the immutable Auth user ID owns the message. */
final class NotificationRecipient {
    private NotificationRecipient() {}

    static long id(Object value) {
        try {
            long id = new BigDecimal(java.util.Objects.toString(value, "")).longValueExact();
            if (id < 1) throw new IllegalArgumentException("Positive recipient ID required");
            return id;
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new IllegalArgumentException("Positive recipient ID required");
        }
    }

    static String email(AuthServiceClient auth, long userId) {
        var user = auth.getUserById(userId);
        if (user != null && id(user.get("id")) == userId
                && user.get("email") instanceof String email && !email.isBlank()) return email;
        throw new IllegalStateException("Notification recipient unavailable");
    }
}
