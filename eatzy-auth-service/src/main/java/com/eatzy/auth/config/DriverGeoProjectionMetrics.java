package com.eatzy.auth.config;

import com.eatzy.auth.repository.DriverGeoProjectionRepository;

import io.micrometer.core.instrument.*;

import org.springframework.context.annotation.*;

@Configuration(proxyBeanMethods = false)
public class DriverGeoProjectionMetrics {
    @Bean
    Gauge driverGeoPending(MeterRegistry registry, DriverGeoProjectionRepository rows) {
        return Gauge.builder(
                        "eatzy.driver.geo.pending",
                        rows,
                        DriverGeoProjectionRepository::countByPublishedFalse)
                .description("Committed driver GEO intents awaiting Redis projection")
                .register(registry);
    }
}
