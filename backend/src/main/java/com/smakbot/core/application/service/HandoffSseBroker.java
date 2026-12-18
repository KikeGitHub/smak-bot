package com.smakbot.core.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Broker en memoria de conexiones Server-Sent Events (SSE) aisladas estrictamente por tenantId.
 * Envía heartbeats cada 25s para evitar cortes por timeout en Nginx / proxies inversos.
 */
@Component
public class HandoffSseBroker {

    private static final Logger log = LoggerFactory.getLogger(HandoffSseBroker.class);

    private final Map<String, CopyOnWriteArrayList<SseEmitter>> emittersByTenant = new ConcurrentHashMap<>();

    public SseEmitter register(String tenantId) {
        String key = normalizeTenant(tenantId);
        SseEmitter emitter = new SseEmitter(0L);
        CopyOnWriteArrayList<SseEmitter> list = emittersByTenant.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>());
        list.add(emitter);

        Runnable cleanup = () -> removeEmitter(key, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());

        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of("tenantId", key, "status", "connected")));
        } catch (IOException ex) {
            cleanup.run();
        }
        return emitter;
    }

    public void publish(String tenantId, HandoffAlertEvent event) {
        if (tenantId == null || tenantId.isBlank() || event == null) {
            return;
        }
        String key = normalizeTenant(tenantId);
        List<SseEmitter> emitters = emittersByTenant.get(key);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event()
                        .name("handoff_alert")
                        .data(event));
            } catch (Exception ex) {
                log.debug("Eliminando SseEmitter inactivo para tenant [{}]: {}", key, ex.getMessage());
                removeEmitter(key, emitter);
            }
        }
    }

    @Scheduled(fixedRate = 25000)
    public void sendHeartbeats() {
        for (Map.Entry<String, CopyOnWriteArrayList<SseEmitter>> entry : emittersByTenant.entrySet()) {
            String tenantKey = entry.getKey();
            for (SseEmitter emitter : entry.getValue()) {
                try {
                    emitter.send(SseEmitter.event().comment("heartbeat"));
                } catch (Exception ex) {
                    removeEmitter(tenantKey, emitter);
                }
            }
        }
    }

    public int activeConnections(String tenantId) {
        List<SseEmitter> list = emittersByTenant.get(normalizeTenant(tenantId));
        return list != null ? list.size() : 0;
    }

    private void removeEmitter(String tenantKey, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = emittersByTenant.get(tenantKey);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                emittersByTenant.remove(tenantKey, list);
            }
        }
    }

    private String normalizeTenant(String tenantId) {
        return tenantId != null ? tenantId.trim().toLowerCase() : "unknown";
    }
}
