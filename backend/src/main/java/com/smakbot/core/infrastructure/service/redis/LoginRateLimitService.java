package com.smakbot.core.infrastructure.service.redis;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Protección contra ataques de fuerza bruta en /api/v1/auth/login.
 * Limita intentos fallidos por combinación IP + usuario usando Redis con fallback en memoria.
 */
@Service
public class LoginRateLimitService {

    private static final Logger log = LoggerFactory.getLogger(LoginRateLimitService.class);
    private static final String KEY_PREFIX = "smakbot:auth:rl:";

    private final StringRedisTemplate redisTemplate;
    private final boolean redisEnabled;
    private final int maxAttempts;
    private final long windowMinutes;

    private record MemoryAttempt(int count, Instant expiresAt) {}
    private final Map<String, MemoryAttempt> memoryFallback = new ConcurrentHashMap<>();

    @Autowired
    public LoginRateLimitService(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            @Value("${smakbot.redis.enabled:true}") boolean redisEnabled,
            @Value("${smakbot.security.login-max-attempts:5}") int maxAttempts,
            @Value("${smakbot.security.login-window-minutes:15}") long windowMinutes) {
        this.redisTemplate = redisTemplate;
        this.redisEnabled = redisEnabled;
        this.maxAttempts = maxAttempts;
        this.windowMinutes = windowMinutes;
    }

    public boolean isBlocked(String clientIp, String username) {
        String key = buildKey(clientIp, username);
        if (redisEnabled && redisTemplate != null) {
            try {
                String val = redisTemplate.opsForValue().get(key);
                if (val != null) {
                    return Integer.parseInt(val) >= maxAttempts;
                }
                return false;
            } catch (Exception e) {
                log.warn("Redis no disponible para rate limit de login. Usando memoria local: {}", e.getMessage());
            }
        }
        return isBlockedInMemory(key);
    }

    public void recordFailure(String clientIp, String username) {
        String key = buildKey(clientIp, username);
        if (redisEnabled && redisTemplate != null) {
            try {
                Long attempts = redisTemplate.opsForValue().increment(key);
                if (attempts != null && attempts == 1L) {
                    redisTemplate.expire(key, Duration.ofMinutes(windowMinutes));
                }
                return;
            } catch (Exception e) {
                log.warn("Redis no disponible al registrar intento fallido. Usando memoria local: {}", e.getMessage());
            }
        }
        recordFailureInMemory(key);
    }

    public void resetAttempts(String clientIp, String username) {
        String key = buildKey(clientIp, username);
        memoryFallback.remove(key);
        if (redisEnabled && redisTemplate != null) {
            try {
                redisTemplate.delete(key);
            } catch (Exception ignored) {
            }
        }
    }

    public long getWindowMinutes() {
        return windowMinutes;
    }

    private boolean isBlockedInMemory(String key) {
        MemoryAttempt attempt = memoryFallback.get(key);
        if (attempt == null) return false;
        if (Instant.now().isAfter(attempt.expiresAt())) {
            memoryFallback.remove(key);
            return false;
        }
        return attempt.count() >= maxAttempts;
    }

    private void recordFailureInMemory(String key) {
        Instant now = Instant.now();
        memoryFallback.compute(key, (k, existing) -> {
            if (existing == null || now.isAfter(existing.expiresAt())) {
                return new MemoryAttempt(1, now.plusSeconds(windowMinutes * 60));
            }
            return new MemoryAttempt(existing.count() + 1, existing.expiresAt());
        });
    }

    private String buildKey(String clientIp, String username) {
        String ip = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        String user = (username == null || username.isBlank()) ? "anonymous" : username.trim().toLowerCase();
        return KEY_PREFIX + ip + ":" + user;
    }
}
