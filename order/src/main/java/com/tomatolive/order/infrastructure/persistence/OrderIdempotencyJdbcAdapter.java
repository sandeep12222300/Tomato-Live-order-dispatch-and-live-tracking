package com.tomatolive.order.infrastructure.persistence;

import com.tomatolive.order.application.port.OrderIdempotencyPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC adapter storing and replaying HTTP idempotency responses in {@code idempotency_keys}.
 */
@Repository
public class OrderIdempotencyJdbcAdapter implements OrderIdempotencyPort {

    private final JdbcTemplate jdbcTemplate;

    public OrderIdempotencyJdbcAdapter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<StoredIdempotencyResponse> find(String scope, String keyValue) {
        List<StoredIdempotencyResponse> results = jdbcTemplate.query("""
                SELECT request_hash, response_status, response_body
                FROM idempotency_keys
                WHERE scope = ? AND key_value = ?
                """,
                (rs, rowNum) -> new StoredIdempotencyResponse(
                        rs.getString("request_hash"),
                        rs.getInt("response_status"),
                        rs.getString("response_body")),
                scope,
                keyValue);
        return results.stream().findFirst();
    }

    @Override
    public void store(String scope,
                      String keyValue,
                      String requestHash,
                      int responseStatus,
                      String responseBody,
                      Instant createdAt,
                      Instant expiresAt) {
        jdbcTemplate.update("""
                INSERT INTO idempotency_keys
                    (id, scope, key_value, request_hash, response_status, response_body, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                UUID.randomUUID(),
                scope,
                keyValue,
                requestHash,
                responseStatus,
                responseBody,
                Timestamp.from(createdAt),
                Timestamp.from(expiresAt));
    }
}
