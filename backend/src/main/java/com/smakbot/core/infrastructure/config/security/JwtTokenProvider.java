package com.smakbot.core.infrastructure.config.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class JwtTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(JwtTokenProvider.class);
    private static final String DEV_FALLBACK_SECRET = "smakbot-dev-only-jwt-secret-change-via-JWT_SECRET-env-var-2026!!";
    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;
    private final long validityInMilliseconds;

    @Autowired
    public JwtTokenProvider(
            @Value("${smakbot.jwt.secret:}") String secret,
            @Value("${smakbot.jwt.expiration-ms:28800000}") long validityInMilliseconds,
            Environment environment) {

        boolean isProd = environment != null && Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> "prod".equalsIgnoreCase(p) || "production".equalsIgnoreCase(p));

        String effectiveSecret = (secret != null) ? secret.trim() : "";

        if (effectiveSecret.isEmpty()) {
            if (isProd) {
                throw new IllegalStateException("JWT_SECRET (smakbot.jwt.secret) es obligatorio en perfil de producción.");
            }
            log.warn("SEGURIDAD: smakbot.jwt.secret / JWT_SECRET no configurado. Usando llave temporal solo para desarrollo.");
            effectiveSecret = DEV_FALLBACK_SECRET;
        } else if (effectiveSecret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("smakbot.jwt.secret debe tener al menos 32 bytes (256 bits) para HS256.");
        }

        this.key = Keys.hmacShaKeyFor(effectiveSecret.getBytes(StandardCharsets.UTF_8));
        this.validityInMilliseconds = validityInMilliseconds;
    }

    /** Constructor auxiliar para pruebas unitarias. */
    public JwtTokenProvider(String secret, long validityInMilliseconds) {
        this(secret, validityInMilliseconds, null);
    }

    public String generateToken(String username, String role, String tenantId, String fullName) {
        Date now = new Date();
        Date validity = new Date(now.getTime() + validityInMilliseconds);

        Map<String, Object> claims = new HashMap<>();
        claims.put("role", role);
        claims.put("tenantId", tenantId);
        claims.put("fullName", fullName);

        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(username)
                .claims(claims)
                .issuedAt(now)
                .expiration(validity)
                .signWith(key)
                .compact();
    }

    public boolean validateToken(String token) {
        try {
            Jwts.parser().verifyWith(key).build().parseSignedClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    public Claims getClaims(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }

    public String getUsername(String token) {
        return getClaims(token).getSubject();
    }

    public String getRole(String token) {
        return getClaims(token).get("role", String.class);
    }

    public String getTenantId(String token) {
        return getClaims(token).get("tenantId", String.class);
    }

    public String getFullName(String token) {
        return getClaims(token).get("fullName", String.class);
    }

    public Date getExpiration(String token) {
        return getClaims(token).getExpiration();
    }

    public long getValidityInSeconds() {
        return Math.max(1L, validityInMilliseconds / 1000L);
    }

    public long getRemainingValidityMilliseconds(String token) {
        try {
            Date expiration = getExpiration(token);
            if (expiration != null) {
                return expiration.getTime() - System.currentTimeMillis();
            }
        } catch (Exception ignored) {
        }
        return 0;
    }
}
