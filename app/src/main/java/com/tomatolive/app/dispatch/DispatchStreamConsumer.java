package com.tomatolive.app.dispatch;

import com.tomatolive.common.domain.model.EntityId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Redis Streams consumer group worker for asynchronous order dispatch.
 * Provides idempotent event processing, worker recovery via pending-entry claiming,
 * retry handling, and dead-letter stream routing.
 */
@Component
public class DispatchStreamConsumer {

    static final String STREAM_DLQ = "dispatch:order-ready:dlq";

    private static final Logger LOG = LoggerFactory.getLogger(DispatchStreamConsumer.class);

    private final StringRedisTemplate redisTemplate;
    private final JdbcTemplate jdbcTemplate;
    private final DispatchEngineService dispatchEngineService;
    private final DispatchMetrics metrics;
    private final String groupName;
    private final String consumerName;
    private final int maxRetries;
    private final Duration claimIdleTimeout;

    private volatile boolean groupInitialized = false;

    public DispatchStreamConsumer(
            StringRedisTemplate redisTemplate,
            JdbcTemplate jdbcTemplate,
            DispatchEngineService dispatchEngineService,
            DispatchMetrics metrics,
            @Value("${tomatolive.dispatch.consumer-group:dispatch-workers}") String groupName,
            @Value("${tomatolive.dispatch.consumer-name:worker-1}") String consumerName,
            @Value("${tomatolive.dispatch.max-retries:5}") int maxRetries,
            @Value("${tomatolive.dispatch.claim-idle-ms:30000}") long claimIdleMs) {
        this.redisTemplate = redisTemplate;
        this.jdbcTemplate = jdbcTemplate;
        this.dispatchEngineService = dispatchEngineService;
        this.metrics = metrics;
        this.groupName = groupName;
        this.consumerName = consumerName;
        this.maxRetries = maxRetries;
        this.claimIdleTimeout = Duration.ofMillis(claimIdleMs);
    }

    @Scheduled(fixedDelayString = "${tomatolive.dispatch.stream-poll-ms:1000}")
    public void pollStream() {
        try {
            ensureConsumerGroup();
            StreamOperations<String, Object, Object> ops = redisTemplate.opsForStream();
            List<MapRecord<String, Object, Object>> records = ops.read(
                    Consumer.from(groupName, consumerName),
                    StreamReadOptions.empty().count(20),
                    StreamOffset.create(OutboxRelayScheduler.STREAM_ORDER_READY, ReadOffset.lastConsumed()));
            if (records != null) {
                for (MapRecord<String, Object, Object> record : records) {
                    processRecord(ops, record, 1L);
                }
            }
        } catch (DataAccessException | NullPointerException ex) {
            LOG.debug("Skipping dispatch stream poll (Redis unavailable): {}", ex.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${tomatolive.dispatch.recovery-interval-ms:15000}")
    public void recoverPendingMessages() {
        try {
            ensureConsumerGroup();
            StreamOperations<String, Object, Object> ops = redisTemplate.opsForStream();
            PendingMessages pending = ops.pending(
                    OutboxRelayScheduler.STREAM_ORDER_READY, groupName, Range.unbounded(), 20);
            if (pending == null || pending.isEmpty()) {
                return;
            }
            for (PendingMessage msg : pending) {
                if (msg.getElapsedTimeSinceLastDelivery().compareTo(claimIdleTimeout) < 0) {
                    continue;
                }
                List<MapRecord<String, Object, Object>> claimed = ops.claim(
                        OutboxRelayScheduler.STREAM_ORDER_READY,
                        groupName,
                        consumerName,
                        claimIdleTimeout,
                        msg.getId());
                if (claimed != null) {
                    for (MapRecord<String, Object, Object> record : claimed) {
                        processRecord(ops, record, msg.getTotalDeliveryCount() + 1);
                    }
                }
            }
        } catch (DataAccessException | NullPointerException ex) {
            LOG.debug("Skipping dispatch recovery sweep (Redis unavailable): {}", ex.getMessage());
        }
    }

    private void processRecord(StreamOperations<String, Object, Object> ops,
                               MapRecord<String, Object, Object> record,
                               long deliveryCount) {
        Map<Object, Object> value = record.getValue();
        String eventId = stringField(value, "outboxId", record.getId().getValue());
        String orderIdRaw = stringField(value, "orderId", null);
        String eventType = stringField(value, "eventType", "ORDER_READY");

        try {
            if (orderIdRaw == null) {
                routeToDlqAndAck(ops, record, "Missing orderId");
                return;
            }
            UUID orderId = UUID.fromString(orderIdRaw);
            if (claimProcessedEvent(eventId, orderId, eventType)) {
                dispatchEngineService.dispatchOrder(EntityId.of(orderId));
                metrics.eventProcessed();
            }
            ops.acknowledge(OutboxRelayScheduler.STREAM_ORDER_READY, groupName, record.getId());
        } catch (Exception ex) {
            LOG.warn("Failed processing dispatch event {} (delivery {}): {}",
                    eventId, deliveryCount, ex.getMessage());
            if (deliveryCount >= maxRetries) {
                routeToDlqAndAck(ops, record, ex.getMessage());
            }
        }
    }

    private boolean claimProcessedEvent(String eventId, UUID orderId, String eventType) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO processed_dispatch_events (event_id, order_id, event_type, processed_at)
                    VALUES (?, ?, ?, ?)
                    """,
                    eventId, orderId, eventType, Timestamp.from(Instant.now()));
            return true;
        } catch (DuplicateKeyException ex) {
            // Already processed by this or another worker — safe idempotent skip
            return false;
        }
    }

    private void routeToDlqAndAck(StreamOperations<String, Object, Object> ops,
                                  MapRecord<String, Object, Object> record,
                                  String error) {
        String payload = stringField(record.getValue(), "payload", "{}");
        String outboxId = stringField(record.getValue(), "outboxId", record.getId().getValue());
        Map<String, String> dlqEntry = Map.of(
                "originalStreamId", record.getId().getValue(),
                "outboxId", outboxId,
                "payload", payload,
                "error", error == null ? "unknown" : error);
        ops.add(StreamRecords.string(dlqEntry).withStreamKey(STREAM_DLQ));
        ops.acknowledge(OutboxRelayScheduler.STREAM_ORDER_READY, groupName, record.getId());
        metrics.eventDlq();
    }

    private void ensureConsumerGroup() {
        if (groupInitialized) {
            return;
        }
        try {
            redisTemplate.opsForStream().createGroup(
                    OutboxRelayScheduler.STREAM_ORDER_READY, ReadOffset.from("0-0"), groupName);
            groupInitialized = true;
        } catch (DataAccessException ex) {
            String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : ex.getMessage();
            if (msg != null && msg.contains("BUSYGROUP")) {
                groupInitialized = true;
            } else {
                throw ex;
            }
        }
    }

    private static String stringField(Map<Object, Object> map, String key, String fallback) {
        Object val = map.get(key);
        return val == null ? fallback : val.toString();
    }
}
