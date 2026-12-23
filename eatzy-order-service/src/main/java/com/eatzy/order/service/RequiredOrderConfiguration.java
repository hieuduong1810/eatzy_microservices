package com.eatzy.order.service;

import com.eatzy.order.designpattern.adapter.SystemConfigServiceClient;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

/** Shared strict parser for required fee and dispatch settings. No free-price fallback. */
public final class RequiredOrderConfiguration {
    private RequiredOrderConfiguration() {}

    public static BigDecimal read(SystemConfigServiceClient client, String key) {
        try {
            var data = client.getSystemConfigurationByKey(key);
            Object raw = data == null ? null : data.get("configValue");
            if (raw == null || raw.toString().length() > 64) throw new IllegalArgumentException();
            var value = new BigDecimal(raw.toString());
            // Bound arithmetic before any scale expansion, and retain DECIMAL(10,2) monetary
            // storage.
            if (value.precision() > 18
                    || value.scale() < -8
                    || value.scale() > 8
                    || value.signum() < 0
                    || value.compareTo(new BigDecimal("99999999.99")) > 0)
                throw new IllegalArgumentException();
            if (key.endsWith("_FEE") && value.stripTrailingZeros().scale() > 2)
                throw new IllegalArgumentException();
            if (key.equals("DRIVER_SEARCH_RADIUS_KM")
                    && (value.signum() == 0 || value.compareTo(new BigDecimal("100")) > 0))
                throw new IllegalArgumentException();
            return value;
        } catch (RuntimeException unavailable) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Required order configuration is unavailable");
        }
    }
}
