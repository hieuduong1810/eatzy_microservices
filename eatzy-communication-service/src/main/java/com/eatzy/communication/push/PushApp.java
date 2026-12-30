package com.eatzy.communication.push;

import java.util.Locale;

/** The apps that show pushes, each with the links that it opens. */
public enum PushApp {
    CUSTOMER("eatzy-customer://home"), DRIVER("eatzy-driver://home"), RESTAURANT("eatzy-restaurant://orders");

    private final String home;

    PushApp(String home) { this.home = home; }

    public String home() { return home; }
    public String order(long id) { return home + "?order=" + id; }
    public String chat(long orderId) { return home + "?chat=" + orderId; }
    public String key() { return name().toLowerCase(Locale.ROOT); }

    public static PushApp of(String key) {
        for (PushApp app : values()) if (app.key().equals(key)) return app;
        throw new IllegalArgumentException("Unknown app");
    }
}
