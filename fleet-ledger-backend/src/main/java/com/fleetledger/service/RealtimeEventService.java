package com.fleetledger.service;

import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class RealtimeEventService {

    private static final long SSE_TIMEOUT_MS = 30L * 60L * 1000L;
    private final Map<String, List<SseEmitter>> channels = new ConcurrentHashMap<>();

    public SseEmitter subscribeOwner(Long ownerId) {
        return subscribe("OWNER_" + ownerId);
    }

    public SseEmitter subscribeSuperOwner() {
        return subscribe("SUPER_OWNER");
    }

    public SseEmitter subscribe(String channelKey) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        channels.computeIfAbsent(channelKey, k -> new CopyOnWriteArrayList<>()).add(emitter);

        emitter.onCompletion(() -> remove(channelKey, emitter));
        emitter.onTimeout(() -> remove(channelKey, emitter));
        emitter.onError(ex -> remove(channelKey, emitter));

        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of("channel", channelKey, "status", "LIVE")));
        } catch (IOException ex) {
            remove(channelKey, emitter);
        }
        return emitter;
    }

    public void publishToOwner(Long ownerId, String eventName, Object payload) {
        send("OWNER_" + ownerId, eventName, payload);
        send("SUPER_OWNER", "owner." + eventName, Map.of("ownerId", ownerId, "data", payload));
    }

    public void publishToSuperOwner(String eventName, Object payload) {
        send("SUPER_OWNER", eventName, payload);
    }

    private void send(String channelKey, String eventName, Object payload) {
        List<SseEmitter> list = channels.get(channelKey);
        if (list == null || list.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name(eventName).data(payload));
            } catch (IOException ex) {
                remove(channelKey, emitter);
            }
        }
    }

    private void remove(String channelKey, SseEmitter emitter) {
        List<SseEmitter> list = channels.get(channelKey);
        if (list != null) {
            list.remove(emitter);
        }
    }
}
