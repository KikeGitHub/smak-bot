package com.smakbot.core.infrastructure.config.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Protección perimetral y prevención de abuso de costos en endpoints públicos /api/v1/chat/**:
 * - POST /api/v1/chat/message: máx. 20 req/min por IP + sessionId.
 * - GET /api/v1/chat/tracking/**: máx. 15 req/min por IP.
 * Respaldado por Redis con fallback automático en memoria local.
 */
@Component
public class ChatRateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ChatRateLimitFilter.class);
    private static final String MSG_KEY_PREFIX = "smakbot:chat:rl:msg:";
    private static final String TRK_KEY_PREFIX = "smakbot:chat:rl:trk:";
    private static final String RST_KEY_PREFIX = "smakbot:chat:rl:rst:";
    private static final String RATE_LIMIT_JSON = "{\"error\": \"Demasiadas solicitudes. Intenta de nuevo en un minuto.\"}";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final boolean redisEnabled;
    private final int messageMaxPerWindow;
    private final int trackingMaxPerWindow;
    private final int resetMaxPerWindow;
    private final long windowSeconds;

    private record MemoryCounter(AtomicInteger count, Instant expiresAt) {}
    private final Map<String, MemoryCounter> memoryFallback = new ConcurrentHashMap<>();

    public ChatRateLimitFilter(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            boolean redisEnabled,
            int messageMaxPerWindow,
            int trackingMaxPerWindow,
            long windowSeconds) {
        this(redisTemplate, objectMapper, redisEnabled, messageMaxPerWindow, trackingMaxPerWindow, 10, windowSeconds);
    }

    @Autowired
    public ChatRateLimitFilter(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            @Value("${smakbot.redis.enabled:true}") boolean redisEnabled,
            @Value("${smakbot.security.chat-message-max-per-minute:20}") int messageMaxPerWindow,
            @Value("${smakbot.security.chat-tracking-max-per-minute:15}") int trackingMaxPerWindow,
            @Value("${smakbot.security.chat-reset-max-per-minute:10}") int resetMaxPerWindow,
            @Value("${smakbot.security.chat-rate-limit-window-seconds:60}") long windowSeconds) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.redisEnabled = redisEnabled;
        this.messageMaxPerWindow = messageMaxPerWindow;
        this.trackingMaxPerWindow = trackingMaxPerWindow;
        this.resetMaxPerWindow = resetMaxPerWindow;
        this.windowSeconds = windowSeconds;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String uri = request.getRequestURI();
        return uri == null || !uri.startsWith("/api/v1/chat/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String uri = request.getRequestURI();
        String method = request.getMethod();
        String clientIp = extractClientIp(request);

        HttpServletRequest requestToPass = request;

        if ("POST".equalsIgnoreCase(method)
                && ("/api/v1/chat/message".equals(uri) || "/api/v1/chat/message/stream".equals(uri))) {
            String sessionId = request.getHeader("X-Session-ID");
            if (!StringUtils.hasText(sessionId)) {
                CachedBodyHttpServletRequest wrapped = new CachedBodyHttpServletRequest(request);
                requestToPass = wrapped;
                sessionId = extractSessionIdFromBody(wrapped.getCachedBody());
            }
            String safeSession = sanitizeKeyPart(StringUtils.hasText(sessionId) ? sessionId : "anonymous");
            String key = MSG_KEY_PREFIX + sanitizeKeyPart(clientIp) + ":" + safeSession;

            if (!tryAcquire(key, messageMaxPerWindow)) {
                log.warn("Rate limit excedido en POST /api/v1/chat/message para IP={}, sessionId={}", clientIp, safeSession);
                writeTooManyRequests(response);
                return;
            }
        } else if ("GET".equalsIgnoreCase(method) && uri.startsWith("/api/v1/chat/tracking/")) {
            String key = TRK_KEY_PREFIX + sanitizeKeyPart(clientIp);
            if (!tryAcquire(key, trackingMaxPerWindow)) {
                log.warn("Rate limit excedido en GET /api/v1/chat/tracking/** para IP={}", clientIp);
                writeTooManyRequests(response);
                return;
            }
        } else if ("POST".equalsIgnoreCase(method) && "/api/v1/chat/reset".equals(uri)) {
            String key = RST_KEY_PREFIX + sanitizeKeyPart(clientIp);
            if (!tryAcquire(key, resetMaxPerWindow)) {
                log.warn("Rate limit excedido en POST /api/v1/chat/reset para IP={}", clientIp);
                writeTooManyRequests(response);
                return;
            }
        }

        filterChain.doFilter(requestToPass, response);
    }

    boolean tryAcquire(String key, int maxRequests) {
        if (redisEnabled && redisTemplate != null) {
            try {
                Long current = redisTemplate.opsForValue().increment(key);
                if (current != null && current == 1L) {
                    redisTemplate.expire(key, Duration.ofSeconds(windowSeconds));
                }
                return current == null || current <= maxRequests;
            } catch (Exception ex) {
                log.warn("Redis no disponible para rate limit de chat [{}]. Usando memoria local: {}", key, ex.getMessage());
            }
        }
        return tryAcquireInMemory(key, maxRequests);
    }

    private boolean tryAcquireInMemory(String key, int maxRequests) {
        Instant now = Instant.now();
        MemoryCounter counter = memoryFallback.compute(key, (k, existing) -> {
            if (existing == null || now.isAfter(existing.expiresAt())) {
                return new MemoryCounter(new AtomicInteger(1), now.plusSeconds(windowSeconds));
            }
            existing.count().incrementAndGet();
            return existing;
        });
        return counter.count().get() <= maxRequests;
    }

    private void writeTooManyRequests(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(RATE_LIMIT_JSON);
    }

    private String extractSessionIdFromBody(byte[] body) {
        if (body == null || body.length == 0) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            String val = root.path("sessionId").asText("");
            return StringUtils.hasText(val) ? val.trim() : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String extractClientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(xff)) {
            return xff.split(",")[0].trim();
        }
        String realIp = req.getHeader("X-Real-IP");
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }
        String remote = req.getRemoteAddr();
        return StringUtils.hasText(remote) ? remote.trim() : "unknown";
    }

    private String sanitizeKeyPart(String raw) {
        return raw.replaceAll("[^a-zA-Z0-9._:-]", "_");
    }

    private static final class CachedBodyHttpServletRequest extends HttpServletRequestWrapper {

        private final byte[] cachedBody;

        CachedBodyHttpServletRequest(HttpServletRequest request) throws IOException {
            super(request);
            this.cachedBody = StreamUtils.copyToByteArray(request.getInputStream());
        }

        byte[] getCachedBody() {
            return cachedBody;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream bais = new ByteArrayInputStream(cachedBody);
            return new ServletInputStream() {
                @Override
                public boolean isFinished() {
                    return bais.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                }

                @Override
                public int read() {
                    return bais.read();
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
