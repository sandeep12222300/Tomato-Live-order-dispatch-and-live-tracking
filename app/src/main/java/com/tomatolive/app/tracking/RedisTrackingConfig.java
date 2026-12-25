package com.tomatolive.app.tracking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.tracking.domain.model.TrackingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Subscribes to Redis Pub/Sub {@code tracking:order:*} and fans out events to local SSE emitters.
 */
@Configuration
@ConditionalOnProperty(name = "tomatolive.tracking.pubsub.enabled", havingValue = "true", matchIfMissing = true)
public class RedisTrackingConfig {

    private static final Logger LOG = LoggerFactory.getLogger(RedisTrackingConfig.class);

    @Bean
    public RedisMessageListenerContainer trackingListenerContainer(
            RedisConnectionFactory connectionFactory,
            SseEmitterRegistry emitterRegistry,
            ObjectMapper objectMapper) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        MessageListener listener = (message, pattern) -> {
            try {
                String json = new String(message.getBody(), StandardCharsets.UTF_8);
                TrackingEvent event = objectMapper.readValue(json, TrackingEvent.class);
                emitterRegistry.broadcast(event);
            } catch (IOException ex) {
                LOG.warn("Failed to deserialize tracking Pub/Sub event: {}", ex.getMessage());
            }
        };
        container.addMessageListener(listener, new PatternTopic(RedisTrackingEventPublisher.CHANNEL_PREFIX + "*"));
        return container;
    }
}
