package com.eatzy.restaurant.service;

import com.eatzy.common.service.SystemSettings;
import com.eatzy.restaurant.client.SystemConfigServiceClient;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** How far a restaurant may be to be listed, from system_configuration. */
@Component
public class RankingRadius {
    private final SystemSettings settings;

    public RankingRadius(SystemConfigServiceClient client) {
        this.settings = new SystemSettings(client::getSystemConfigurationByKey);
    }

    public BigDecimal km() {
        return settings.decimal("RESTAURANT_RANKING_RADIUS_KM", BigDecimal.TEN, BigDecimal.ONE, BigDecimal.valueOf(50));
    }
}
