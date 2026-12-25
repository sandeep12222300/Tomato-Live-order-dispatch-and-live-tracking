package com.tomatolive.app.tracking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.tracking.application.port.TrackingEventPublisher;
import com.tomatolive.tracking.domain.model.TrackingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Publishes tracking events to Redis Pub/Sub channel {@code tracking:order:<orderId>}
 * for cross-instance fan-out. Falls back to local broadcast if Redis is unavailable.
 */
@Component
public class RedisTrackingEventPublisher implements TrackingEventPublisher {

    public static final String CHANNEL_PREFIX = "tracking:order:";

    private static final Logger LOG = LoggerFactory.getLogger(RedisTrackingEventPublisher.class);

    private final StringRedisTemplate redisTemplate;
    private final SseEmitterRegistry emitterRegistry;
    private final ObjectMapper objectMapper;

    public RedisTrackingEventPublisher(StringRedisTemplate redisTemplate,
                                       SseEmitterRegistry emitterRegistry,
                                       ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.emitterRegistry = emitterRegistry;
        this.objectMapper = objectMapper;
    }

    @Override
    public void publish(TrackingEvent event) {
        String channel = CHANNEL_PREFIX + event.orderId();
        try {
            String json = objectMapper.writeValueAsString(event);
            redisTemplate.convertAndSend(channel, json);
        } catch (JsonProcessingException ex) {
            LOG.warn("Failed to serialize tracking event {}: {}", event.eventId(), ex.getMessage());
        } catch (DataAccessException | IllegalArgumentException | NullPointerException ex) {
            LOG.warn("Redis Pub/Sub unavailable for order {}; broadcasting locally", event.orderId());
            emitterRegistry.broadcast(event);
        }
    }
}
