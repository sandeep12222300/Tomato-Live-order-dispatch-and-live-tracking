package com.tomatolive.app.dispatch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Relays unpublished {@code ORDER_READY} transactional outbox events to Redis Streams.
 * Never holds database locks while communicating with Redis.
 */
@Component
public class OutboxRelayScheduler {

    static final String STREAM_ORDER_READY = "dispatch:order-ready";
    static final String STREAM_PAYMENT_EVENTS = "payments:events";

    private static final Logger LOG = LoggerFactory.getLogger(OutboxRelayScheduler.class);

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redisTemplate;
    private final DispatchMetrics metrics;
    private final int batchSize;
    private final int maxRetries;

    public OutboxRelayScheduler(
            JdbcTemplate jdbcTemplate,
            StringRedisTemplate redisTemplate,
            DispatchMetrics metrics,
            @Value("${tomatolive.dispatch.outbox-batch-size:50}") int batchSize,
            @Value("${tomatolive.dispatch.max-retries:5}") int maxRetries) {
        this.jdbcTemplate = jdbcTemplate;
        this.redisTemplate = redisTemplate;
        this.metrics = metrics;
        this.batchSize = batchSize;
        this.maxRetries = maxRetries;
    }

    @Scheduled(fixedDelayString = "${tomatolive.dispatch.outbox-poll-ms:2000}")
    public void relayPendingEvents() {
        List<OutboxRow> rows = jdbcTemplate.query("""
                SELECT id, aggregate_id, event_type, payload, retry_count
                FROM outbox_events
                WHERE status = 'PENDING' AND event_type IN ('ORDER_READY', 'PAYMENT_SUCCEEDED')
                ORDER BY created_at ASC
                LIMIT ?
                """,
                (rs, rowNum) -> new OutboxRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getString("event_type"),
                        rs.getString("payload"),
                        rs.getInt("retry_count")),
                batchSize);

        for (OutboxRow row : rows) {
            publishSingle(row);
        }
    }

    private void publishSingle(OutboxRow row) {
        try {
            String targetStream = "PAYMENT_SUCCEEDED".equals(row.eventType())
                    ? STREAM_PAYMENT_EVENTS
                    : STREAM_ORDER_READY;
            String idField = "PAYMENT_SUCCEEDED".equals(row.eventType()) ? "paymentId" : "orderId";
            Map<String, String> message = Map.of(
                    "outboxId", row.id().toString(),
                    "eventType", row.eventType(),
                    idField, row.aggregateId().toString(),
                    "payload", row.payload());
            redisTemplate.opsForStream().add(StreamRecords.string(message).withStreamKey(targetStream));

            jdbcTemplate.update(
                    "UPDATE outbox_events SET status = 'PUBLISHED', published_at = ? "
                            + "WHERE id = ? AND status = 'PENDING'",
                    Timestamp.from(Instant.now()), row.id());
            metrics.outboxPublished();
        } catch (DataAccessException ex) {
            int nextRetry = row.retryCount() + 1;
            String nextStatus = nextRetry >= maxRetries ? "FAILED" : "PENDING";
            jdbcTemplate.update(
                    "UPDATE outbox_events SET retry_count = ?, status = ? WHERE id = ? AND status = 'PENDING'",
                    nextRetry, nextStatus, row.id());
            metrics.outboxFailed();
            LOG.warn("Failed to relay outbox event {} (attempt {}/{}): {}",
                    row.id(), nextRetry, maxRetries, ex.getMessage());
        }
    }

    private record OutboxRow(UUID id, UUID aggregateId, String eventType, String payload, int retryCount) {
    }
}
