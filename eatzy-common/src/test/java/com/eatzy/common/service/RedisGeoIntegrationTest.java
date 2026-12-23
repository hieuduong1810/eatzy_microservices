package com.eatzy.common.service;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.*;

import java.math.BigDecimal;
import java.util.*;

@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_REDIS", matches = "true")
class RedisGeoIntegrationTest {
    LettuceConnectionFactory connection;
    RedisTemplate<String, Object> redis;
    RedisGeoService service;
    Long driver = Math.abs(UUID.randomUUID().getMostSignificantBits());

    @BeforeEach
    void setup() {
        connection = new LettuceConnectionFactory("127.0.0.1", 16379);
        connection.afterPropertiesSet();
        connection.start();
        redis = new RedisTemplate<>();
        redis.setConnectionFactory(connection);
        redis.setKeySerializer(new StringRedisSerializer());
        redis.setValueSerializer(new GenericJackson2JsonRedisSerializer());
        redis.afterPropertiesSet();
        service = new RedisGeoService(redis);
    }

    @AfterEach
    void close() {
        service.removeDriverLocation(driver);
        redis.delete("geo:drivers:state:" + driver);
        connection.destroy();
    }

    @Test
    void freshDriverCanBeFoundButAnExpiredHeartbeatCannot() {
        service.updateDriverLocation(driver, new BigDecimal("10.5"), new BigDecimal("106.5"));
        assertThat(service.getDriverLocation(driver)).isNotNull();
        assertThat(
                        service.findNearbyDrivers(
                                        new BigDecimal("10.5"), new BigDecimal("106.5"), 1.0, 10)
                                .getContent())
                .hasSize(1);
        redis.opsForZSet()
                .add(
                        "geo:drivers:last-seen",
                        driver.toString(),
                        System.currentTimeMillis() - 61000);
        assertThat(service.getDriverLocation(driver)).isNull();
        assertThat(
                        service.findNearbyDrivers(
                                        new BigDecimal("10.5"), new BigDecimal("106.5"), 1.0, 10)
                                .getContent())
                .isEmpty();
    }

    @Test
    void cleanupOnlyRemovesStaleMembersAndNewHeartbeatRestoresEligibility() {
        service.updateDriverLocation(driver, new BigDecimal("10.5"), new BigDecimal("106.5"));
        redis.opsForZSet()
                .add(
                        "geo:drivers:last-seen",
                        driver.toString(),
                        System.currentTimeMillis() - 61000);
        service.cleanupStaleLocations();
        assertThat(redis.opsForGeo().position("geo:drivers:active", driver.toString()).get(0))
                .isNull();
        service.updateDriverLocation(driver, new BigDecimal("10.5"), new BigDecimal("106.5"));
        service.cleanupStaleLocations();
        assertThat(service.getDriverLocation(driver)).isNotNull();
    }

    @Test
    void invalidCoordinatesAreRejectedWithoutPoisoningGeoIndex() {
        assertThatThrownBy(
                        () ->
                                service.updateDriverLocation(
                                        driver, new BigDecimal("90"), BigDecimal.ZERO))
                .hasMessageContaining("400");
        assertThat(service.getDriverLocation(driver)).isNull();
    }

    @Test
    void bulkLocationsDeduplicateAndNeverRefreshAnExpiredHeartbeat() {
        service.updateDriverLocation(driver, new BigDecimal("10.5"), new BigDecimal("106.5"));
        Double seen = redis.opsForZSet().score("geo:drivers:last-seen", driver.toString());
        var locations = service.getDriverLocations(List.of(driver, driver));
        assertThat(locations).containsOnlyKeys(driver);
        assertThat(locations.get(driver).getX()).isCloseTo(106.5, within(0.00001));
        assertThat(redis.opsForZSet().score("geo:drivers:last-seen", driver.toString()))
                .isEqualTo(seen);
        redis.opsForZSet()
                .add(
                        "geo:drivers:last-seen",
                        driver.toString(),
                        System.currentTimeMillis() - 61000);
        assertThat(service.getDriverLocations(List.of(driver))).isEmpty();
    }

    @Test
    void bulkLocationsValidateBoundsAndReturnEmptyForMissingMembers() {
        assertThat(service.getDriverLocations(List.of())).isEmpty();
        assertThat(service.getDriverLocations(List.of(driver))).isEmpty();
        assertThatThrownBy(
                        () ->
                                service.getDriverLocations(
                                        java.util.Collections.nCopies(101, driver)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.getDriverLocations(List.of(-1L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    String version(long profile, long sequence) {
        return String.format(java.util.Locale.ROOT, "%019d:%019d", profile, sequence);
    }

    void project(long sequence, boolean online, java.time.Instant observed) {
        service.applyDriverProjection(
                driver,
                version(1, sequence),
                online,
                new BigDecimal("10.5"),
                new BigDecimal("106.5"),
                observed);
    }

    @Test
    void offlineFenceRejectsGpsAndDelayedOlderOnlineProjection() {
        project(2, false, java.time.Instant.EPOCH);
        project(1, true, java.time.Instant.now());
        assertThatThrownBy(
                        () ->
                                service.updateDriverLocation(
                                        driver, new BigDecimal("10.5"), new BigDecimal("106.5")))
                .hasMessageContaining("409");
        assertThat(service.getDriverLocation(driver)).isNull();
        assertThat(redis.getExpire("geo:drivers:state:" + driver)).isEqualTo(-1L);
    }

    @Test
    void newerOnlineVersionRestoresGpsAfterOffline() {
        project(2, false, java.time.Instant.EPOCH);
        project(3, true, java.time.Instant.EPOCH);
        assertThat(service.getDriverLocation(driver)).isNull();
        service.updateDriverLocation(driver, new BigDecimal("10.5"), new BigDecimal("106.5"));
        assertThat(service.getDriverLocation(driver)).isNotNull();
    }

    @Test
    void delayedOlderOfflineProjectionCannotRemoveNewerOnlineLocation() {
        project(3, true, java.time.Instant.now());
        project(2, false, java.time.Instant.EPOCH);
        assertThat(service.getDriverLocation(driver)).isNotNull();
    }

    @Test
    void replayAndRepairCannotExtendTheOriginalHeartbeat() {
        var observed = java.time.Instant.now().minusSeconds(20);
        project(1, true, observed);
        Double before = redis.opsForZSet().score("geo:drivers:last-seen", driver.toString());
        project(1, true, observed);
        assertThat(redis.opsForZSet().score("geo:drivers:last-seen", driver.toString()))
                .isEqualTo(before);
        assertThat(before.longValue()).isEqualTo(observed.toEpochMilli());
    }

    @Test
    void delayedSeedDoesNotOverwriteNewerLiveGps() {
        service.updateDriverLocation(driver, new BigDecimal("10.6"), new BigDecimal("106.6"));
        project(1, true, java.time.Instant.now().minusSeconds(2));
        assertThat(service.getDriverLocation(driver).getY()).isCloseTo(10.6, within(0.00001));
    }

    @Test
    void repairedOnlineGateDoesNotInventPresenceFromAnExpiredSeed() {
        project(1, true, java.time.Instant.now().minusSeconds(61));
        assertThat(service.getDriverLocation(driver)).isNull();
        redis.delete("geo:drivers:state:" + driver);
        project(1, true, java.time.Instant.now().minusSeconds(61));
        assertThat(service.getDriverLocation(driver)).isNull();
    }

    @Test
    void aNewProfileVersionFencesDelayedWorkFromTheDeletedProfile() {
        service.applyDriverProjection(
                driver,
                version(2, 1),
                true,
                new BigDecimal("10.5"),
                new BigDecimal("106.5"),
                java.time.Instant.now());
        service.applyDriverProjection(
                driver, version(1, 999), false, null, null, java.time.Instant.EPOCH);
        assertThat(service.getDriverLocation(driver)).isNotNull();
    }
}
