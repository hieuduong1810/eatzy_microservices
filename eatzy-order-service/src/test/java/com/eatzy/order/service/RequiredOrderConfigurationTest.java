package com.eatzy.order.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.order.designpattern.adapter.SystemConfigServiceClient;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

class RequiredOrderConfigurationTest {
    final SystemConfigServiceClient client = mock(SystemConfigServiceClient.class);

    @ParameterizedTest
    @ValueSource(
            strings = {
                "-1",
                "NaN",
                "Infinity",
                "1e1000000000",
                "1e-1000000000",
                "100000000",
                "12.345",
                "invalid",
                ""
            })
    void malformedPricingFailsClosed(String raw) {
        when(client.getSystemConfigurationByKey("DELIVERY_BASE_FEE"))
                .thenReturn(Map.of("configValue", raw));
        assertThatThrownBy(() -> RequiredOrderConfiguration.read(client, "DELIVERY_BASE_FEE"))
                .hasMessageContaining("503");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "15000", "99999999.99"})
    void validFeeKeepsItsExactValue(String raw) {
        when(client.getSystemConfigurationByKey("DELIVERY_BASE_FEE"))
                .thenReturn(Map.of("configValue", raw));
        assertThat(RequiredOrderConfiguration.read(client, "DELIVERY_BASE_FEE"))
                .isEqualByComparingTo(raw);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "100.01"})
    void radiusHonorsRedisContract(String raw) {
        when(client.getSystemConfigurationByKey("DRIVER_SEARCH_RADIUS_KM"))
                .thenReturn(Map.of("configValue", raw));
        assertThatThrownBy(() -> RequiredOrderConfiguration.read(client, "DRIVER_SEARCH_RADIUS_KM"))
                .hasMessageContaining("503");
    }

    @Test
    void missingOrUnavailableConfigHasSanitizedFailure() {
        assertThatThrownBy(() -> RequiredOrderConfiguration.read(client, "DELIVERY_BASE_FEE"))
                .hasMessageContaining("503");
        when(client.getSystemConfigurationByKey(anyString()))
                .thenThrow(new IllegalStateException("SYNTHETIC_PRIVATE_DETAIL"));
        assertThatThrownBy(() -> RequiredOrderConfiguration.read(client, "DELIVERY_BASE_FEE"))
                .hasMessageNotContaining("SYNTHETIC_PRIVATE_DETAIL");
    }
}
