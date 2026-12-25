package com.tomatolive.app.tracking;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sends periodic SSE heartbeats to keep connections open through proxies and detect dead clients.
 */
@Component
public class SseHeartbeatScheduler {

    private final SseEmitterRegistry emitterRegistry;

    public SseHeartbeatScheduler(SseEmitterRegistry emitterRegistry) {
        this.emitterRegistry = emitterRegistry;
    }

    @Scheduled(fixedDelayString = "${tomatolive.tracking.sse-heartbeat-ms:15000}")
    public void sendHeartbeats() {
        emitterRegistry.sendHeartbeats();
    }
}
