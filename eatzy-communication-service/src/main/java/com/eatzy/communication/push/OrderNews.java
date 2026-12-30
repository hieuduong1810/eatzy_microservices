package com.eatzy.communication.push;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;

/**
 * The words of the pushes about an order. The apps say the same while they run (describeCustomer.ts,
 * describeDriver.ts, describeKitchen.ts): change both together. Null where there is nothing to tell.
 */
public final class OrderNews {
    private static final Duration HOUR = Duration.ofHours(1);
    /** An offer goes on to the next driver soon. */
    private static final Duration OFFER = Duration.ofSeconds(60);
    private static final Duration NEW_ORDER = Duration.ofMinutes(15);
    private static final Set<String> CANCELLED = Set.of("REJECTED", "CANCELLED");

    private OrderNews() {}

    /** `action` is what the order service did; the status alone does not tell an offer from its answer. */
    public record Change(long orderId, String action, String previous, String status, String restaurant,
            String driver, BigDecimal total, boolean isPaidOnline) {
        boolean isNewStatus() { return !status.equals(previous); }
    }

    public static PushNews forCustomer(Change change) {
        String restaurant = or(change.restaurant(), "The store");
        String driver = or(change.driver(), "Your driver");
        if (change.previous() == null && "PENDING".equals(change.status()))
            return change.isPaidOnline() ? customer(change, "Payment received", "Your order was sent to " + restaurant + ".") : null;
        if (!change.isNewStatus() && !CANCELLED.contains(change.status())) return null;
        return switch (change.status()) {
            case "PREPARING" -> customer(change, "Order confirmed", restaurant + " is preparing your food.");
            case "DRIVER_ASSIGNED" -> customer(change, "Driver found", driver + " is on the way to " + restaurant + ".");
            case "READY" -> customer(change, "Food is ready", restaurant + " is waiting for the driver.");
            case "PICKED_UP" -> customer(change, "On the way", driver + " has your food and is coming to you.");
            case "ARRIVED" -> customer(change, "Driver arrived", driver + " is waiting for you.");
            case "DELIVERED" -> customer(change, "Order delivered", "Enjoy your meal from " + restaurant + "!");
            case "REJECTED", "CANCELLED" -> customer(change, "Order cancelled", "Your order at " + restaurant + " could not be completed.");
            default -> null;
        };
    }

    public static PushNews forRestaurant(Change change) {
        PushApp app = PushApp.RESTAURANT;
        if (change.previous() == null && "PENDING".equals(change.status()))
            return news(app, "order-" + change.orderId(), "New order #" + change.orderId(),
                    (change.total() == null ? "" : money(change.total()) + ". ") + "Waiting for your confirmation.",
                    app.order(change.orderId()), NEW_ORDER);
        if ("DRIVER_ASSIGNED".equals(change.status()) && change.isNewStatus())
            return news(app, "order-" + change.orderId(), "Driver found for order #" + change.orderId(),
                    "The driver is on the way to your store.", app.order(change.orderId()), HOUR);
        return null;
    }

    /** Those who cook do not confirm orders: they hear of one once it is to be cooked. */
    public static PushNews forKitchen(Change change) {
        PushApp app = PushApp.RESTAURANT;
        if (!change.isNewStatus()) return null;
        if ("PREPARING".equals(change.status()))
            return news(app, "order-" + change.orderId(), "Order #" + change.orderId() + " to cook",
                    "It was confirmed. Mark it ready when it is done.", app.order(change.orderId()), HOUR);
        if (CANCELLED.contains(change.status()) && change.previous() != null && !"PENDING".equals(change.previous()))
            return news(app, "order-" + change.orderId(), "Order #" + change.orderId() + " was cancelled",
                    "You can stop cooking it.", app.order(change.orderId()), HOUR);
        return null;
    }

    public static PushNews forDriver(Change change) {
        PushApp app = PushApp.DRIVER;
        String restaurant = or(change.restaurant(), "the store");
        if ("RESERVE_DRIVER".equals(change.action()))
            return news(app, "offer-" + change.orderId(), "New delivery offer",
                    restaurant + " · open the app to see the way and what you earn", app.order(change.orderId()), OFFER);
        if ("READY".equals(change.status()) && change.isNewStatus())
            return news(app, "order-" + change.orderId(), "Order is ready", "Pick it up at " + restaurant + ".",
                    app.order(change.orderId()), HOUR);
        if (CANCELLED.contains(change.status()))
            return news(app, "order-" + change.orderId(), "Order cancelled", "The order from " + restaurant + " was cancelled.",
                    app.home(), HOUR);
        return null;
    }

    /** `sender` is the name of the one who writes. */
    public static PushNews forMessage(PushApp app, long orderId, String sender, String message) {
        return news(app, "chat-" + orderId, or(sender, app == PushApp.CUSTOMER ? "Driver" : "Customer"), message,
                app.chat(orderId), HOUR);
    }

    private static PushNews customer(Change change, String title, String body) {
        return news(PushApp.CUSTOMER, "order-" + change.orderId(), title, body, PushApp.CUSTOMER.order(change.orderId()), HOUR);
    }

    private static PushNews news(PushApp app, String id, String title, String body, String url, Duration usefulFor) {
        return new PushNews(app, id, title, body, url, usefulFor);
    }

    private static String money(BigDecimal value) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(value) + "đ";
    }

    private static String or(String value, String other) { return value == null || value.isBlank() ? other : value.trim(); }
}
