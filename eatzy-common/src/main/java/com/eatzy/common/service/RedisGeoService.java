package com.eatzy.common.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.data.geo.*;
import org.springframework.data.redis.connection.RedisGeoCommands.*;
import org.springframework.data.redis.core.*;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.serializer.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
@ConditionalOnBean(RedisTemplate.class)
public class RedisGeoService {
    private static final String GEO = "geo:drivers:active", SEEN = "geo:drivers:last-seen";
    private static final long AGE_MS = 60000;
    private static final DefaultRedisScript<Long> PROJECT =
            new DefaultRedisScript<>(
                    """
        local previous=redis.call('GET',KEYS[3])
        if previous and string.sub(previous,1,39)>ARGV[1] then return 0 end
        redis.call('SET',KEYS[3],ARGV[1]..'|'..ARGV[2])
        if ARGV[2]=='0' then
          redis.call('ZREM',KEYS[1],ARGV[3]);redis.call('ZREM',KEYS[2],ARGV[3]);return 1
        end
        local clock=redis.call('TIME');local now=tonumber(clock[1])*1000+math.floor(tonumber(clock[2])/1000)
        local observed=tonumber(ARGV[6]);local seen=redis.call('ZSCORE',KEYS[2],ARGV[3])
        if observed>=now-60000 and observed<=now+5000 and (not seen or tonumber(seen)<observed) then
          redis.call('GEOADD',KEYS[1],ARGV[5],ARGV[4],ARGV[3]);redis.call('ZADD',KEYS[2],observed,ARGV[3])
          redis.call('EXPIRE',KEYS[1],86400);redis.call('EXPIRE',KEYS[2],86400)
        end
        return 1
        """,
                    Long.class);
    private static final DefaultRedisScript<Long> UPDATE =
            new DefaultRedisScript<>(
                    """
        local state=redis.call('GET',KEYS[3])
        if state and string.sub(state,-1)=='0' then return 0 end
        redis.call('GEOADD',KEYS[1],ARGV[1],ARGV[2],ARGV[3])
        redis.call('ZADD',KEYS[2],ARGV[4],ARGV[3])
        redis.call('EXPIRE',KEYS[1],86400);redis.call('EXPIRE',KEYS[2],86400)
        return 1
        """,
                    Long.class);
    private static final DefaultRedisScript<Long> REMOVE =
            new DefaultRedisScript<>(
                    "redis.call('ZREM',KEYS[1],ARGV[1]);return redis.call('ZREM',KEYS[2],ARGV[1])",
                    Long.class);
    private static final DefaultRedisScript<Long> CLEAN =
            new DefaultRedisScript<>(
                    """
        local stale=redis.call('ZRANGEBYSCORE',KEYS[2],'-inf',ARGV[1],'LIMIT',0,500)
        for _,member in ipairs(stale) do redis.call('ZREM',KEYS[1],member);redis.call('ZREM',KEYS[2],member) end
        return #stale
        """,
                    Long.class);
    private final RedisTemplate<String, Object> redis;
    private final GeoOperations<String, Object> geo;

    public RedisGeoService(RedisTemplate<String, Object> redis) {
        this.redis = redis;
        this.geo = redis.opsForGeo();
    }

    private String member(Long id) {
        @SuppressWarnings("unchecked")
        RedisSerializer<Object> serializer = (RedisSerializer<Object>) redis.getValueSerializer();
        return new String(serializer.serialize(id.toString()), StandardCharsets.UTF_8);
    }

    private Long script(DefaultRedisScript<Long> script, String... args) {
        return script(script, List.of(GEO, SEEN), args);
    }

    private Long script(DefaultRedisScript<Long> script, List<String> keys, String... args) {
        try {
            return redis.execute(
                    script,
                    new StringRedisSerializer(),
                    new GenericToStringSerializer<>(Long.class),
                    keys,
                    (Object[]) args);
        } catch (Exception e) {
            throw unavailable();
        }
    }

    public static void validateCoordinates(Long id, BigDecimal lat, BigDecimal lng) {
        if (id == null
                || id <= 0
                || lat == null
                || lng == null
                || lat.abs().compareTo(new BigDecimal("85.05112878")) > 0
                || lng.abs().compareTo(new BigDecimal("180")) > 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid driver coordinates");
    }

    private static String stateKey(Long id) {
        return "geo:drivers:state:" + id;
    }

    public void applyDriverProjection(
            Long id,
            String version,
            boolean online,
            BigDecimal lat,
            BigDecimal lng,
            java.time.Instant observedAt) {
        if (id == null
                || id <= 0
                || version == null
                || !version.matches("[0-9]{19}:[0-9]{19}")
                || observedAt == null)
            throw new IllegalArgumentException("Invalid driver projection");
        if (online && !java.time.Instant.EPOCH.equals(observedAt))
            validateCoordinates(id, lat, lng);
        Long applied =
                script(
                        PROJECT,
                        List.of(GEO, SEEN, stateKey(id)),
                        version,
                        online ? "1" : "0",
                        member(id),
                        lat == null ? "0" : lat.toPlainString(),
                        lng == null ? "0" : lng.toPlainString(),
                        Long.toString(observedAt.toEpochMilli()));
        if (!Long.valueOf(0).equals(applied) && !Long.valueOf(1).equals(applied))
            throw unavailable();
    }

    public void updateDriverLocation(Long id, BigDecimal lat, BigDecimal lng) {
        validateCoordinates(id, lat, lng);
        Long result =
                script(
                        UPDATE,
                        List.of(GEO, SEEN, stateKey(id)),
                        lng.toPlainString(),
                        lat.toPlainString(),
                        member(id),
                        Long.toString(System.currentTimeMillis()));
        if (Long.valueOf(0).equals(result))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Driver is offline");
        if (!Long.valueOf(1).equals(result)) throw unavailable();
    }

    public Point getDriverLocation(Long id) {
        try {
            Double score = redis.opsForZSet().score(SEEN, id.toString());
            if (score == null || score < System.currentTimeMillis() - AGE_MS) return null;
            var positions = geo.position(GEO, id.toString());
            return positions == null || positions.isEmpty() ? null : positions.get(0);
        } catch (Exception e) {
            throw unavailable();
        }
    }

    /** Two Redis commands for an entire order page; never refreshes heartbeat on reads. */
    public Map<Long, Point> getDriverLocations(Collection<Long> ids) {
        if (ids == null || ids.size() > 100 || ids.stream().anyMatch(id -> id == null || id <= 0))
            throw new IllegalArgumentException("Provide at most 100 valid driver IDs");
        var unique = new ArrayList<>(new LinkedHashSet<>(ids));
        if (unique.isEmpty()) return Map.of();
        try {
            Object[] members = unique.stream().map(Object::toString).toArray();
            var seen = redis.opsForZSet().score(SEEN, members);
            var positions = geo.position(GEO, members);
            if (seen == null
                    || positions == null
                    || seen.size() != unique.size()
                    || positions.size() != unique.size()) throw unavailable();
            var result = new LinkedHashMap<Long, Point>();
            long cutoff = System.currentTimeMillis() - AGE_MS;
            for (int i = 0; i < unique.size(); i++)
                if (seen.get(i) != null && seen.get(i) >= cutoff && positions.get(i) != null)
                    result.put(unique.get(i), positions.get(i));
            return Map.copyOf(result);
        } catch (Exception failure) {
            throw unavailable();
        }
    }

    @SuppressWarnings("deprecation")
    public GeoResults<GeoLocation<Object>> findNearbyDrivers(
            BigDecimal lat, BigDecimal lng, Double radius, Integer limit) {
        if (lat == null
                || lng == null
                || radius == null
                || !Double.isFinite(radius)
                || radius <= 0
                || radius > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid driver search area");
        int wanted = limit == null ? 50 : Math.max(1, Math.min(100, limit));
        try {
            var results =
                    geo.radius(
                            GEO,
                            new Circle(
                                    new Point(lng.doubleValue(), lat.doubleValue()),
                                    new Distance(radius, DistanceUnit.KILOMETERS)),
                            GeoRadiusCommandArgs.newGeoRadiusArgs()
                                    .includeDistance()
                                    .includeCoordinates()
                                    .sortAscending()
                                    .limit(Math.min(500, wanted * 5)));
            if (results == null || results.getContent().isEmpty())
                return new GeoResults<>(List.of());
            Object[] members =
                    results.getContent().stream().map(r -> r.getContent().getName()).toArray();
            List<Double> scores = redis.opsForZSet().score(SEEN, members);
            List<GeoResult<GeoLocation<Object>>> fresh = new ArrayList<>();
            long cutoff = System.currentTimeMillis() - AGE_MS;
            for (int i = 0; i < members.length && fresh.size() < wanted; i++)
                if (scores.get(i) != null && scores.get(i) >= cutoff)
                    fresh.add(results.getContent().get(i));
            return new GeoResults<>(fresh);
        } catch (Exception e) {
            throw unavailable();
        }
    }

    public void removeDriverLocation(Long id) {
        script(REMOVE, member(id));
    }

    public Long getActiveDriverCount() {
        try {
            return redis.opsForZSet()
                    .count(SEEN, System.currentTimeMillis() - AGE_MS, Double.POSITIVE_INFINITY);
        } catch (Exception e) {
            throw unavailable();
        }
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 10000)
    public void cleanupStaleLocations() {
        script(CLEAN, Long.toString(System.currentTimeMillis() - AGE_MS - 1));
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "Driver location storage is unavailable");
    }
}
