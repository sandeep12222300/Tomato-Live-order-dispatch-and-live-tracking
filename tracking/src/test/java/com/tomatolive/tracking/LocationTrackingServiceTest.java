package com.tomatolive.tracking;

import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.ServiceUnavailableException;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
import com.tomatolive.tracking.application.port.RiderStatusPort;
import com.tomatolive.tracking.application.service.DefaultRiderAvailabilityService;
import com.tomatolive.tracking.application.service.LocationIngestionService;
import com.tomatolive.tracking.application.service.LocationIngestionService.IngestionResult;
import com.tomatolive.tracking.domain.model.RiderLocation;
import com.tomatolive.tracking.infrastructure.redis.RedisRiderLocationAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LocationTrackingServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-25T06:00:00Z");

    @Test
    void rejectsStaleUpdatesAndOnlyMarksOnlineOnce() {
        EntityId riderId = EntityId.generate();
        InMemoryLocationRepo repo = new InMemoryLocationRepo();
        RecordingStatusPort statusPort = new RecordingStatusPort();
        DefaultRiderAvailabilityService availability =
                new DefaultRiderAvailabilityService(repo, statusPort, Duration.ofSeconds(60));
        LocationIngestionService service = new LocationIngestionService(
                id -> { }, repo, availability, Clock.fixed(NOW, ZoneOffset.UTC));

        // First ping: marks rider online once
        IngestionResult first = service.ingest(riderId, 12.97, 77.59, NOW.minusSeconds(10));
        assertThat(first.status()).isEqualTo("accepted");
        assertThat(statusPort.onlineCalls.get()).isEqualTo(1);

        // Newer ping (5s later): updates Redis, ZERO extra DB online updates
        IngestionResult second = service.ingest(riderId, 12.98, 77.60, NOW.minusSeconds(5));
        assertThat(second.status()).isEqualTo("accepted");
        assertThat(statusPort.onlineCalls.get()).isEqualTo(1);

        // Older out-of-order ping: rejected as stale, coordinates preserved
        IngestionResult stale = service.ingest(riderId, 12.00, 77.00, NOW.minusSeconds(8));
        assertThat(stale.status()).isEqualTo("stale_ignored");
        assertThat(repo.findByRiderId(riderId).orElseThrow().latitude()).isEqualTo(12.98);
    }

    @Test
    void rejectsSpoofedRiderIdentityAndFarFutureTimestamp() {
        EntityId riderId = EntityId.generate();
        InMemoryLocationRepo repo = new InMemoryLocationRepo();
        DefaultRiderAvailabilityService availability =
                new DefaultRiderAvailabilityService(repo, new RecordingStatusPort(), Duration.ofSeconds(60));

        LocationIngestionService unauthorized = new LocationIngestionService(
                id -> {
                    throw new AccessDeniedException("Mismatch");
                },
                repo, availability, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThatThrownBy(() -> unauthorized.ingest(riderId, 12.97, 77.59, NOW))
                .isInstanceOf(AccessDeniedException.class);

        LocationIngestionService authorized = new LocationIngestionService(
                id -> { }, repo, availability, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThatThrownBy(() -> authorized.ingest(riderId, 12.97, 77.59, NOW.plusSeconds(120)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void detectsAndMarksOnlySilentRidersOfflineAfter60Seconds() {
        EntityId silentRider = EntityId.generate();
        EntityId activeRider = EntityId.generate();
        InMemoryLocationRepo repo = new InMemoryLocationRepo();
        RecordingStatusPort statusPort = new RecordingStatusPort();
        DefaultRiderAvailabilityService availability =
                new DefaultRiderAvailabilityService(repo, statusPort, Duration.ofSeconds(60));

        repo.upsertIfNewer(new RiderLocation(silentRider, 12.97, 77.59, NOW.minusSeconds(61)));
        repo.upsertIfNewer(new RiderLocation(activeRider, 12.98, 77.60, NOW.minusSeconds(10)));

        int offlineCount = availability.markSilentRidersOffline(NOW);
        assertThat(offlineCount).isEqualTo(1);
        assertThat(statusPort.offlineRiders).containsExactly(silentRider);
        assertThat(repo.findByRiderId(silentRider)).isEmpty();
        assertThat(repo.findByRiderId(activeRider)).isPresent();
    }

    @Test
    void concurrentOutOfOrderWritesKeepNewestCoordinates() throws Exception {
        EntityId riderId = EntityId.generate();
        InMemoryLocationRepo repo = new InMemoryLocationRepo();
        DefaultRiderAvailabilityService availability =
                new DefaultRiderAvailabilityService(repo, new RecordingStatusPort(), Duration.ofSeconds(60));
        LocationIngestionService service = new LocationIngestionService(
                id -> { }, repo, availability, Clock.fixed(NOW, ZoneOffset.UTC));

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 1; i <= 20; i++) {
                final int offset = i;
                futures.add(pool.submit(() -> service.ingest(
                        riderId, 12.0 + offset * 0.01, 77.0 + offset * 0.01,
                        NOW.minusSeconds(25 - offset))));
            }
            for (Future<?> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdown();
        }

        RiderLocation winner = repo.findByRiderId(riderId).orElseThrow();
        assertThat(winner.recordedAt()).isEqualTo(NOW.minusSeconds(5));
        assertThat(winner.latitude()).isEqualTo(12.20);
    }

    @Test
    void handlesRedisOutagesGracefully() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(), anyList(), any(), any(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("Redis down"));
        when(redis.execute(any(), anyList(), any()))
                .thenThrow(new RedisConnectionFailureException("Redis down"));
        when(redis.opsForGeo()).thenThrow(new RedisConnectionFailureException("Redis down"));

        RedisRiderLocationAdapter adapter = new RedisRiderLocationAdapter(redis);
        EntityId riderId = EntityId.generate();

        assertThatThrownBy(() -> adapter.upsertIfNewer(new RiderLocation(riderId, 12.97, 77.59, NOW)))
                .isInstanceOf(ServiceUnavailableException.class);
        assertThat(adapter.findByRiderId(riderId)).isEmpty();
        assertThat(adapter.evictSilentRiders(NOW)).isEmpty();
        assertThat(adapter.findNearby(12.97, 77.59, 5.0, 10)).isEmpty();
    }

    private static final class InMemoryLocationRepo implements RiderLocationRepository {
        private final Map<EntityId, RiderLocation> store = new ConcurrentHashMap<>();

        @Override
        public synchronized UpdateOutcome upsertIfNewer(RiderLocation location) {
            RiderLocation existing = store.get(location.riderId());
            if (existing == null) {
                store.put(location.riderId(), location);
                return UpdateOutcome.NEWLY_ONLINE;
            }
            if (!location.recordedAt().isAfter(existing.recordedAt())) {
                return UpdateOutcome.STALE_IGNORED;
            }
            store.put(location.riderId(), location);
            return UpdateOutcome.UPDATED;
        }

        @Override
        public Optional<RiderLocation> findByRiderId(EntityId riderId) {
            return Optional.ofNullable(store.get(riderId));
        }

        @Override
        public Optional<Instant> findLastSeen(EntityId riderId) {
            return findByRiderId(riderId).map(RiderLocation::recordedAt);
        }

        @Override
        public synchronized List<EntityId> evictSilentRiders(Instant cutoff) {
            List<EntityId> evicted = new ArrayList<>();
            store.entrySet().removeIf(entry -> {
                if (!entry.getValue().recordedAt().isAfter(cutoff)) {
                    evicted.add(entry.getKey());
                    return true;
                }
                return false;
            });
            return evicted;
        }
    }

    private static final class RecordingStatusPort implements RiderStatusPort {
        private final AtomicInteger onlineCalls = new AtomicInteger();
        private final List<EntityId> offlineRiders = new ArrayList<>();

        @Override
        public int markOnlineIfOffline(EntityId riderId, Instant updatedAt) {
            onlineCalls.incrementAndGet();
            return 1;
        }

        @Override
        public int markOffline(List<EntityId> riderIds, Instant updatedAt) {
            offlineRiders.addAll(riderIds);
            return riderIds.size();
        }
    }
}
