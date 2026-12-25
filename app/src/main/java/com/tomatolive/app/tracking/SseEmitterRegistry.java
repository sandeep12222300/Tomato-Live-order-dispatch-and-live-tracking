package com.tomatolive.app.tracking;

import com.tomatolive.tracking.domain.model.TrackingEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe registry managing multiple SSE subscribers per order.
 * Cleans up disconnected, timed-out, and errored emitters immediately.
 */
@Component
public class SseEmitterRegistry {

    private static final long RECONNECT_DELAY_MS = 3000L;

    private final ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>> subscribers = new ConcurrentHashMap<>();

    public SseEmitter register(String orderId, long timeoutMs) {
        SseEmitter emitter = new SseEmitter(timeoutMs);
        subscribers.computeIfAbsent(orderId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        Runnable cleanup = () -> remove(orderId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());
        return emitter;
    }

    public void remove(String orderId, SseEmitter emitter) {
        subscribers.computeIfPresent(orderId, (key, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }

    public void broadcast(TrackingEvent event) {
        List<SseEmitter> orderSubscribers = subscribers.get(event.orderId());
        if (orderSubscribers == null || orderSubscribers.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : orderSubscribers) {
            sendEvent(event.orderId(), emitter, event);
        }
    }

    public void sendEvent(String orderId, SseEmitter emitter, TrackingEvent event) {
        try {
            emitter.send(SseEmitter.event()
                    .id(event.eventId())
                    .name(event.type().wireName())
                    .reconnectTime(RECONNECT_DELAY_MS)
                    .data(event.data()));
        } catch (IOException | IllegalStateException ex) {
            remove(orderId, emitter);
            try {
                emitter.completeWithError(ex);
            } catch (Exception ignored) {
                // Already closed or completed
            }
        }
    }

    public void sendHeartbeats() {
        Instant now = Instant.now();
        for (Map.Entry<String, CopyOnWriteArrayList<SseEmitter>> entry : subscribers.entrySet()) {
            String orderId = entry.getKey();
            for (SseEmitter emitter : entry.getValue()) {
                try {
                    emitter.send(SseEmitter.event()
                            .name("heartbeat")
                            .data(Map.of("timestamp", now.toString())));
                } catch (IOException | IllegalStateException ex) {
                    remove(orderId, emitter);
                }
            }
        }
    }

    public int activeSubscriberCount(String orderId) {
        List<SseEmitter> list = subscribers.get(orderId);
        return list == null ? 0 : list.size();
    }

    public int totalSubscriberCount() {
        return subscribers.values().stream().mapToInt(List::size).sum();
    }
}
