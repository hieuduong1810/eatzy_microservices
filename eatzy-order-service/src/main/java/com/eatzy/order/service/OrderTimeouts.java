package com.eatzy.order.service;

import com.eatzy.common.service.SystemSettings;
import com.eatzy.order.designpattern.adapter.SystemConfigServiceClient;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Waiting times from system_configuration. The service file only holds the values used without that table. */
@Component
public class OrderTimeouts {
    private final SystemSettings settings;
    private final int restaurantMinutes;
    private final int driverSearchMinutes;
    private final int driverAcceptSeconds;

    public OrderTimeouts(
            SystemConfigServiceClient client,
            @Value("${app.cleanup.restaurant-timeout-minutes:15}") int restaurantMinutes,
            @Value("${app.cleanup.driver-timeout-minutes:30}") int driverSearchMinutes,
            @Value("${app.cleanup.driver-accept-timeout-seconds:30}") int driverAcceptSeconds) {
        this.settings = new SystemSettings(client::getSystemConfigurationByKey);
        this.restaurantMinutes = restaurantMinutes;
        this.driverSearchMinutes = driverSearchMinutes;
        this.driverAcceptSeconds = driverAcceptSeconds;
    }

    public int restaurantResponseMinutes() {
        return settings.whole("RESTAURANT_RESPONSE_TIMEOUT_MINUTES", restaurantMinutes, 1, 1440);
    }

    public int driverSearchMinutes() {
        return settings.whole("DRIVER_ASSIGNMENT_TIMEOUT_MINUTES", driverSearchMinutes, 1, 1440);
    }

    public int driverAcceptSeconds() {
        return settings.whole("DRIVER_ACCEPT_TIMEOUT_SEC", driverAcceptSeconds, 10, 600);
    }
}
