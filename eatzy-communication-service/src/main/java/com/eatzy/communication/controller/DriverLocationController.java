package com.eatzy.communication.controller;

import com.eatzy.common.service.RedisGeoService;
import com.eatzy.communication.config.WebSocketSessionRegistry;
import com.eatzy.communication.designpattern.adapter.*;
import com.eatzy.communication.designpattern.factory.NotificationFactory;
import com.eatzy.communication.dto.DriverLocationUpdate;
import com.eatzy.communication.service.WebSocketService;

import org.springframework.messaging.MessagingException;
import org.springframework.messaging.handler.annotation.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Controller;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Controller
public class DriverLocationController {
    private record Eligibility(boolean online, long expires) {}

    private final Map<Long, Eligibility> profiles = new ConcurrentHashMap<>();

    private record UpdateWindow(long attemptedAt, boolean busy) {}

    private final Map<Long, UpdateWindow> lastUpdate = new ConcurrentHashMap<>();
    private final RedisGeoService geo;
    private final WebSocketService sockets;
    private final AuthServiceClient auth;
    private final OrderServiceClient orders;
    private final NotificationFactory notifications;
    private final WebSocketSessionRegistry sessions;

    public DriverLocationController(
            RedisGeoService geo,
            WebSocketService sockets,
            AuthServiceClient auth,
            OrderServiceClient orders,
            NotificationFactory notifications,
            WebSocketSessionRegistry sessions) {
        this.geo = geo;
        this.sockets = sockets;
        this.auth = auth;
        this.orders = orders;
        this.notifications = notifications;
        this.sessions = sessions;
    }

    @MessageMapping("/driver/location")
    public void updateDriverLocation(
            @Payload DriverLocationUpdate location,
            Principal principal,
            @Header("simpSessionId") String sessionId) {
        var session = sessions.require(sessionId);
        if (principal == null || !session.matches(principal.getName(), "ROLE_DRIVER"))
            throw new MessagingException("Driver session required");
        if (location == null
                || location.getLatitude() == null
                || location.getLongitude() == null
                || location.getLatitude().abs().compareTo(new BigDecimal("85.05112878")) > 0
                || location.getLongitude().abs().compareTo(new BigDecimal("180")) > 0)
            throw new MessagingException("Invalid coordinates");
        Long driver = session.userId();
        long now = System.currentTimeMillis();
        var accepted = new java.util.concurrent.atomic.AtomicReference<UpdateWindow>();
        lastUpdate.compute(
                driver,
                (id, previous) -> {
                    if (previous != null
                            && (previous.busy() || now - previous.attemptedAt() < 2000))
                        return previous;
                    var window = new UpdateWindow(now, true);
                    accepted.set(window);
                    return window;
                });
        UpdateWindow window = accepted.get();
        if (window == null) return;
        try {
            publish(driver, location, now);
        } finally {
            // Failed calls also consume the rate window. Do not hold a map-bin lock during RPCs.
            lastUpdate.computeIfPresent(
                    driver,
                    (id, current) ->
                            current == window
                                    ? new UpdateWindow(window.attemptedAt(), false)
                                    : current);
        }
    }

    private void publish(Long id, DriverLocationUpdate location, long now) {
        Eligibility eligibility = profiles.get(id);
        if (eligibility == null || eligibility.expires() <= now) {
            var profile = auth.getDriverProfileByUserId(id);
            boolean online =
                    profile != null
                            && Boolean.TRUE.equals(profile.get("isActive"))
                            && Set.of("AVAILABLE", "UNAVAILABLE")
                                    .contains(Objects.toString(profile.get("status"), ""));
            eligibility = new Eligibility(online, now + 5000);
            profiles.put(id, eligibility);
        }
        if (!eligibility.online()) {
            geo.removeDriverLocation(id);
            throw new MessagingException("Driver is offline");
        }
        var target = orders.getDriverLocationTarget(id);
        if (target == null) throw new MessagingException("Location recipient unavailable");
        if (!target.isEmpty()
                && (!(target.get("customerEmail") instanceof String email) || email.isBlank()))
            throw new MessagingException("Invalid location recipient");
        location.setTimestamp(Instant.ofEpochMilli(now));
        geo.updateDriverLocation(id, location.getLatitude(), location.getLongitude());
        if (!target.isEmpty())
            sockets.pushNotification(
                    notifications.createDriverLocationNotification(
                            (String) target.get("customerEmail"),
                            location.getLatitude(),
                            location.getLongitude()));
    }

    @Scheduled(fixedDelay = 60000)
    public void prune() {
        long now = System.currentTimeMillis();
        profiles.entrySet().removeIf(e -> e.getValue().expires() < now);
        lastUpdate
                .entrySet()
                .removeIf(e -> !e.getValue().busy() && e.getValue().attemptedAt() < now - 60000);
    }
}
