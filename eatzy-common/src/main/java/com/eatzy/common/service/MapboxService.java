package com.eatzy.common.service;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
public class MapboxService {

    private final RestTemplate restTemplate;

    @Value("${mapbox.access.token}")
    private String accessToken;

    @Value("${mapbox.directions-base-url:https://api.mapbox.com/directions/v5/mapbox/driving/}")
    private String directionsBaseUrl;

    public MapboxService(
            @Value("${app.http.mapbox.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${app.http.mapbox.read-timeout-ms:5000}") int readTimeoutMs) {
        if (connectTimeoutMs <= 0 || readTimeoutMs <= 0) {
            throw new IllegalArgumentException("Mapbox timeouts must be positive");
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        this.restTemplate = new RestTemplate(factory);
    }

    public BigDecimal getDrivingDistance(
            BigDecimal startLat, BigDecimal startLon, BigDecimal endLat, BigDecimal endLon) {
        try {
            return getRequiredDrivingDistance(startLat, startLon, endLat, endLon);
        } catch (org.springframework.web.server.ResponseStatusException unavailable) {
            // Preserve the existing optional-distance contract for legacy quote callers.
            return null;
        }
    }

    /** Distinguishes an unreachable route (null) from provider failure (503). */
    public BigDecimal getRequiredDrivingDistance(
            BigDecimal startLat, BigDecimal startLon, BigDecimal endLat, BigDecimal endLon) {
        if (startLat == null || startLon == null || endLat == null || endLon == null) return null;
        if (startLat.compareTo(endLat) == 0 && startLon.compareTo(endLon) == 0)
            return BigDecimal.ZERO;
        try {
            String url =
                    UriComponentsBuilder.fromUriString(directionsBaseUrl)
                            .path(startLon + "," + startLat + ";" + endLon + "," + endLat)
                            .queryParam("access_token", accessToken)
                            .queryParam("geometries", "geojson")
                            .toUriString();
            Map<?, ?> response = restTemplate.getForObject(url, Map.class);
            if (response != null
                    && ("NoRoute".equals(response.get("code"))
                            || "NoSegment".equals(response.get("code")))) return null;
            if (response != null
                    && response.get("code") != null
                    && !"Ok".equals(response.get("code")))
                throw new IllegalArgumentException("Unexpected routing response code");
            if (response == null || !(response.get("routes") instanceof List<?> routes))
                throw new IllegalArgumentException("Missing routing result");
            if (routes.isEmpty()) return null;
            if (!(routes.get(0) instanceof Map<?, ?> route)
                    || !(route.get("distance") instanceof Number meters))
                throw new IllegalArgumentException("Invalid routing distance");
            BigDecimal distance = new BigDecimal(meters.toString());
            if (distance.signum() < 0)
                throw new IllegalArgumentException("Invalid routing distance");
            return distance.movePointLeft(3);
        } catch (RuntimeException failure) {
            // Provider exception messages can contain the token-bearing URL.
            log.warn("Mapbox request failed ({})", failure.getClass().getSimpleName());
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "Routing provider is unavailable");
        }
    }
}
