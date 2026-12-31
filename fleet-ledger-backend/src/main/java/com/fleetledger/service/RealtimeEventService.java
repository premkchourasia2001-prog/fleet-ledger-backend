package com.fleetledger.service;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Service
public class RealtimeEventService {

    private static final long SSE_TIMEOUT_MS = 30L * 60L * 1000L;
    private static final int MAX_EMITTERS_PER_CHANNEL = 100;

    private final Map<String, List<SseEmitter>> channels = new ConcurrentHashMap<>();
    private final AtomicLong eventCounter = new AtomicLong(0L);

    public SseEmitter subscribeOwner(Long ownerId) {
        if (ownerId == null || ownerId <= 0) {
            throw new IllegalArgumentException("ownerId must be positive");
        }
        return subscribe("OWNER_" + ownerId);
    }

    public SseEmitter subscribeSuperOwner() {
        return subscribe("SUPER_OWNER");
    }

    public SseEmitter subscribe(String channelKey) {
        if (channelKey == null || channelKey.isBlank()) {
            throw new IllegalArgumentException("channelKey is required");
        }

        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        List<SseEmitter> list = channels.computeIfAbsent(channelKey, k -> new CopyOnWriteArrayList<>());

        if (list.size() >= MAX_EMITTERS_PER_CHANNEL) {
            SseEmitter oldest = list.stream().findFirst().orElse(null);
            if (oldest != null) {
                remove(channelKey, oldest);
                try {
                    oldest.complete();
                } catch (Exception ignored) {
                }
            }
        }

        list.add(emitter);

        emitter.onCompletion(() -> remove(channelKey, emitter));
        emitter.onTimeout(() -> {
            remove(channelKey, emitter);
            emitter.complete();
        });
        emitter.onError(ex -> remove(channelKey, emitter));

        try {
            emitter.send(SseEmitter.event()
                    .id(String.valueOf(eventCounter.incrementAndGet()))
                    .name("connected")
                    .data(Map.of(
                            "channel", channelKey,
                            "status", "LIVE",
                            "timestampMs", System.currentTimeMillis()
                    )));
        } catch (Exception ex) {
            log.debug("Failed initial SSE handshake on channel {}", channelKey, ex);
            remove(channelKey, emitter);
            try {
                emitter.completeWithError(ex);
            } catch (Exception ignored) {
            }
        }
        return emitter;
    }

    public void publishToOwner(Long ownerId, String eventName, Object payload) {
        if (ownerId == null || eventName == null || eventName.isBlank()) {
            return;
        }
        String normalizedEvent = eventName.trim();
        send("OWNER_" + ownerId, normalizedEvent, payload);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("ownerId", ownerId);
        envelope.put("event", normalizedEvent);
        envelope.put("timestampMs", System.currentTimeMillis());
        envelope.put("data", payload);
        send("SUPER_OWNER", "owner." + normalizedEvent, envelope);
    }

    public void publishToSuperOwner(String eventName, Object payload) {
        if (eventName == null || eventName.isBlank()) {
            return;
        }
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event", eventName.trim());
        envelope.put("timestampMs", System.currentTimeMillis());
        envelope.put("data", payload);
        send("SUPER_OWNER", eventName.trim(), envelope);
    }

    @Scheduled(fixedDelay = 25000L)
    public void sendHeartbeat() {
        if (channels.isEmpty()) {
            return;
        }
        for (Map.Entry<String, List<SseEmitter>> entry : channels.entrySet()) {
            send(entry.getKey(), "heartbeat", Map.of("timestampMs", System.currentTimeMillis()));
        }
    }

    public int activeSubscriberCount(String channelKey) {
        List<SseEmitter> list = channels.get(channelKey);
        return list == null ? 0 : list.size();
    }

    private void send(String channelKey, String eventName, Object payload) {
        List<SseEmitter> list = channels.get(channelKey);
        if (list == null || list.isEmpty()) {
            return;
        }
        String eventId = String.valueOf(eventCounter.incrementAndGet());
        for (SseEmitter emitter : List.copyOf(list)) {
            try {
                SseEmitter.SseEventBuilder event = SseEmitter.event()
                        .id(eventId)
                        .name(eventName)
                        .reconnectTime(3000L);
                if (payload != null) {
                    event.data(payload);
                }
                emitter.send(event);
            } catch (Exception ex) {
                log.debug("Dropping dead SSE emitter on channel {} for event {}", channelKey, eventName, ex);
                remove(channelKey, emitter);
                try {
                    emitter.completeWithError(ex);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void remove(String channelKey, SseEmitter emitter) {
        channels.computeIfPresent(channelKey, (k, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }

    @PreDestroy
    public void shutdown() {
        channels.forEach((key, list) -> {
            for (SseEmitter emitter : List.copyOf(list)) {
                try {
                    emitter.complete();
                } catch (Exception ignored) {
                }
            }
        });
        channels.clear();
    }
}