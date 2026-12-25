package com.tomatolive.tracking.infrastructure.redis;

import com.tomatolive.common.domain.exception.ServiceUnavailableException;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.application.port.NearbyRiderFinder;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
import com.tomatolive.tracking.domain.model.RiderLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoRadiusCommandArgs;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Redis GEO + ZSET adapter implementing atomic monotonic location updates,
 * O(log N + M) silent-rider eviction, and geospatial nearby-rider search.
 * Degrades gracefully when Redis is temporarily unavailable.
 */
@Repository
public class RedisRiderLocationAdapter implements RiderLocationRepository, NearbyRiderFinder {

    static final String KEY_RIDERS_GEO = "riders:geo";
    static final String KEY_RIDERS_LAST_SEEN = "riders:last_seen";

    private static final Logger LOG = LoggerFactory.getLogger(RedisRiderLocationAdapter.class);

    // Returns: 0 = stale/ignored, 1 = updated newer, 2 = newly online (first seen or after eviction)
    private static final DefaultRedisScript<Long> UPSERT_IF_NEWER_SCRIPT = new DefaultRedisScript<>("""
            local currentTs = redis.call('ZSCORE', KEYS[2], ARGV[1])
            if currentTs and tonumber(ARGV[4]) <= tonumber(currentTs) then
                return 0
            end
            redis.call('GEOADD', KEYS[1], ARGV[2], ARGV[3], ARGV[1])
            redis.call('ZADD', KEYS[2], ARGV[4], ARGV[1])
            if not currentTs then
                return 2
            end
            return 1
            """, Long.class);

    // Atomically finds and evicts riders silent at or before cutoffEpochMillis
    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> EVICT_SILENT_SCRIPT = new DefaultRedisScript<>("""
            local silent = redis.call('ZRANGEBYSCORE', KEYS[2], '-inf', ARGV[1])
            for i = 1, #silent do
                local riderId = silent[i]
                redis.call('ZREM', KEYS[1], riderId)
                redis.call('ZREM', KEYS[2], riderId)
            end
            return silent
            """, List.class);

    private final StringRedisTemplate redisTemplate;

    public RedisRiderLocationAdapter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public UpdateOutcome upsertIfNewer(RiderLocation location) {
        try {
            Long result = redisTemplate.execute(
                    UPSERT_IF_NEWER_SCRIPT,
                    List.of(KEY_RIDERS_GEO, KEY_RIDERS_LAST_SEEN),
                    location.riderId().toString(),
                    Double.toString(location.longitude()),
                    Double.toString(location.latitude()),
                    Long.toString(location.recordedAt().toEpochMilli()));
            if (result == null || result == 0L) {
                return UpdateOutcome.STALE_IGNORED;
            }
            return result == 2L ? UpdateOutcome.NEWLY_ONLINE : UpdateOutcome.UPDATED;
        } catch (DataAccessException ex) {
            LOG.warn("Redis unavailable while ingesting location for rider {}: {}",
                    location.riderId(), ex.getMessage());
            throw new ServiceUnavailableException("Location service is temporarily unavailable", ex);
        }
    }

    @Override
    public Optional<RiderLocation> findByRiderId(EntityId riderId) {
        try {
            List<Point> points = redisTemplate.opsForGeo().position(KEY_RIDERS_GEO, riderId.toString());
            if (points == null || points.isEmpty() || points.getFirst() == null) {
                return Optional.empty();
            }
            Point point = points.getFirst();
            Instant lastSeen = findLastSeenInternal(riderId.toString()).orElse(Instant.EPOCH);
            // Redis Point stores (x=longitude, y=latitude)
            return Optional.of(new RiderLocation(riderId, point.getY(), point.getX(), lastSeen));
        } catch (DataAccessException ex) {
            LOG.warn("Redis unavailable while reading location for rider {}: {}", riderId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<Instant> findLastSeen(EntityId riderId) {
        try {
            return findLastSeenInternal(riderId.toString());
        } catch (DataAccessException ex) {
            LOG.warn("Redis unavailable while reading last-seen for rider {}: {}", riderId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<EntityId> evictSilentRiders(Instant cutoff) {
        try {
            @SuppressWarnings("rawtypes")
            List evicted = redisTemplate.execute(
                    EVICT_SILENT_SCRIPT,
                    List.of(KEY_RIDERS_GEO, KEY_RIDERS_LAST_SEEN),
                    Long.toString(cutoff.toEpochMilli()));
            if (evicted == null || evicted.isEmpty()) {
                return List.of();
            }
            List<EntityId> result = new ArrayList<>(evicted.size());
            for (Object entry : evicted) {
                result.add(EntityId.of(entry.toString()));
            }
            return result;
        } catch (DataAccessException ex) {
            LOG.warn("Redis unavailable during silent-rider sweep: {}", ex.getMessage());
            return List.of();
        }
    }

    @Override
    public List<NearbyRider> findNearby(double latitude, double longitude, double radiusKm, int limit) {
        if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
            throw new IllegalArgumentException("Latitude must be a finite number between -90 and 90");
        }
        if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
            throw new IllegalArgumentException("Longitude must be a finite number between -180 and 180");
        }
        if (!Double.isFinite(radiusKm) || radiusKm <= 0.0) {
            throw new IllegalArgumentException("radiusKm must be positive");
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        try {
            Circle area = new Circle(new Point(longitude, latitude), new Distance(radiusKm, Metrics.KILOMETERS));
            GeoRadiusCommandArgs args = GeoRadiusCommandArgs.newGeoRadiusArgs()
                    .includeCoordinates()
                    .includeDistance()
                    .sortAscending()
                    .limit(limit);
            GeoResults<GeoLocation<String>> results = redisTemplate.opsForGeo().radius(KEY_RIDERS_GEO, area, args);
            if (results == null || results.getContent().isEmpty()) {
                return List.of();
            }
            List<NearbyRider> nearby = new ArrayList<>(results.getContent().size());
            for (GeoResult<GeoLocation<String>> result : results.getContent()) {
                GeoLocation<String> content = result.getContent();
                Point point = content.getPoint();
                double distanceKm = result.getDistance() == null ? 0.0 : result.getDistance().getValue();
                Instant lastSeen = findLastSeenInternal(content.getName()).orElse(Instant.EPOCH);
                nearby.add(new NearbyRider(
                        EntityId.of(content.getName()),
                        point.getY(),
                        point.getX(),
                        distanceKm,
                        lastSeen));
            }
            return nearby;
        } catch (DataAccessException ex) {
            LOG.warn("Redis unavailable during nearby-rider search: {}", ex.getMessage());
            return List.of();
        }
    }

    private Optional<Instant> findLastSeenInternal(String riderId) {
        Double score = redisTemplate.opsForZSet().score(KEY_RIDERS_LAST_SEEN, riderId);
        return score == null ? Optional.empty() : Optional.of(Instant.ofEpochMilli(score.longValue()));
    }
}
