package com.smakbot.core.infrastructure.adapter.in.web;

import com.smakbot.core.infrastructure.adapter.in.web.dto.AuthResponse;
import com.smakbot.core.infrastructure.adapter.in.web.dto.ChangePasswordRequest;
import com.smakbot.core.infrastructure.adapter.in.web.dto.LoginRequest;
import com.smakbot.core.infrastructure.config.security.JwtAuthenticationFilter;
import com.smakbot.core.infrastructure.config.security.JwtTokenProvider;
import com.smakbot.core.infrastructure.persistence.entity.TenantEntity;
import com.smakbot.core.infrastructure.persistence.entity.UserEntity;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataTenantRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataUserRepository;
import com.smakbot.core.infrastructure.service.redis.JwtBlacklistService;
import com.smakbot.core.infrastructure.service.redis.LoginRateLimitService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication & JWT", description = "Autenticación multitenant persistida en PostgreSQL, emisión JWT, rate limiting y revocación en Redis")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final SpringDataUserRepository userRepository;
    private final SpringDataTenantRepository tenantRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final JwtBlacklistService jwtBlacklistService;
    private final LoginRateLimitService loginRateLimitService;

    public AuthController(SpringDataUserRepository userRepository,
                          SpringDataTenantRepository tenantRepository,
                          PasswordEncoder passwordEncoder,
                          JwtTokenProvider jwtTokenProvider,
                          JwtBlacklistService jwtBlacklistService,
                          LoginRateLimitService loginRateLimitService) {
        this.userRepository = userRepository;
        this.tenantRepository = tenantRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.jwtBlacklistService = jwtBlacklistService;
        this.loginRateLimitService = loginRateLimitService;
    }

    @PostMapping("/login")
    @Operation(summary = "Iniciar sesión y obtener JWT", description = "Valida credenciales contra PostgreSQL (app_users) con BCrypt y protección anti fuerza bruta")
    public ResponseEntity<?> login(@RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        if (request == null || request.getUsername() == null || request.getPassword() == null
                || request.getUsername().isBlank() || request.getPassword().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Usuario y contraseña requeridos."));
        }

        String username = request.getUsername().trim();
        String password = request.getPassword();
        String clientIp = extractClientIp(httpRequest);

        if (loginRateLimitService.isBlocked(clientIp, username)) {
            log.warn("Login bloqueado por exceso de intentos fallidos: user={}, ip={}", username, clientIp);
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of(
                    "error", "Demasiados intentos fallidos. Intente nuevamente en " + loginRateLimitService.getWindowMinutes() + " minutos."
            ));
        }

        Optional<UserEntity> userOpt = userRepository.findByUsernameIgnoreCase(username);
        if (userOpt.isEmpty()) {
            loginRateLimitService.recordFailure(clientIp, username);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Credenciales incorrectas. Verifique usuario o contraseña."));
        }

        UserEntity user = userOpt.get();
        if (!user.isActive()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Esta cuenta de usuario está desactivada. Contacte al Super Administrador."));
        }

        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            loginRateLimitService.recordFailure(clientIp, username);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Credenciales incorrectas. Verifique usuario o contraseña."));
        }

        boolean isSuperAdmin = "ROLE_SUPER_ADMIN".equalsIgnoreCase(user.getRole())
                || "SUPER_ADMIN".equalsIgnoreCase(user.getRole());

        String effectiveTenantId = user.getTenantId();
        if (!isSuperAdmin) {
            if (effectiveTenantId == null || effectiveTenantId.isBlank()) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("error", "El usuario no tiene un comercio (tenant) asignado."));
            }
            Optional<TenantEntity> tenantOpt = tenantRepository.findById(effectiveTenantId);
            if (tenantOpt.isEmpty() || !tenantOpt.get().isActive()) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("error", "El comercio asignado se encuentra suspendido o inactivo. Contacte a soporte."));
            }
        } else if (effectiveTenantId == null || effectiveTenantId.isBlank()) {
            effectiveTenantId = tenantRepository.findAll().stream()
                    .filter(TenantEntity::isActive)
                    .map(TenantEntity::getId)
                    .findFirst()
                    .orElse("smak");
        }

        loginRateLimitService.resetAttempts(clientIp, username);

        String normalizedRole = isSuperAdmin ? "ROLE_SUPER_ADMIN" : "ROLE_TENANT_ADMIN";
        String token = jwtTokenProvider.generateToken(
                user.getUsername(),
                normalizedRole,
                effectiveTenantId,
                user.getFullName()
        );

        long maxAgeSeconds = jwtTokenProvider.getValidityInSeconds();
        org.springframework.http.ResponseCookie cookie = buildSessionCookie(token, maxAgeSeconds, httpRequest);

        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.SET_COOKIE, cookie.toString())
                .body(new AuthResponse(
                        token,
                        user.getUsername(),
                        user.getFullName(),
                        normalizedRole,
                        effectiveTenantId,
                        maxAgeSeconds
                ));
    }

    @GetMapping("/me")
    @Operation(summary = "Obtener información del usuario autenticado", description = "Retorna el estado de sesión y perfil del JWT activo (vía Cookie HttpOnly o Bearer)")
    public ResponseEntity<?> getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof JwtAuthenticationFilter.AuthenticatedUser principal)) {
            return ResponseEntity.ok(Map.of("authenticated", false));
        }

        return ResponseEntity.ok(Map.of(
                "authenticated", true,
                "username", principal.username(),
                "role", principal.role(),
                "tenantId", principal.tenantId() != null ? principal.tenantId() : "",
                "fullName", principal.fullName() != null ? principal.fullName() : ""
        ));
    }

    @PostMapping("/change-password")
    @Operation(summary = "Cambiar contraseña del usuario autenticado", description = "Valida la contraseña actual y actualiza el hash BCrypt en PostgreSQL")
    public ResponseEntity<?> changePassword(@RequestBody ChangePasswordRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof JwtAuthenticationFilter.AuthenticatedUser principal)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Sesión no autenticada."));
        }

        if (request == null || request.getCurrentPassword() == null || request.getNewPassword() == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Debe proporcionar la contraseña actual y la nueva contraseña."));
        }
        if (request.getNewPassword().trim().length() < 8) {
            return ResponseEntity.badRequest().body(Map.of("error", "La nueva contraseña debe tener al menos 8 caracteres."));
        }

        Optional<UserEntity> userOpt = userRepository.findByUsernameIgnoreCase(principal.username());
        if (userOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Usuario no encontrado."));
        }

        UserEntity user = userOpt.get();
        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPasswordHash())) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", "La contraseña actual es incorrecta."));
        }

        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword().trim()));
        userRepository.save(user);
        log.info("Contraseña actualizada exitosamente para el usuario {}", user.getUsername());

        return ResponseEntity.ok(Map.of("message", "Contraseña actualizada correctamente."));
    }

    @PostMapping("/logout")
    @Operation(summary = "Cerrar sesión e invalidar JWT", description = "Revoca el token JWT activo agregándolo a la blacklist de Redis y expira la cookie HttpOnly")
    public ResponseEntity<?> logout(HttpServletRequest request) {
        String token = extractTokenFromRequest(request);
        if (token != null && !token.isBlank()) {
            jwtBlacklistService.blacklist(token);
        }
        SecurityContextHolder.clearContext();
        org.springframework.http.ResponseCookie clearCookie = buildSessionCookie("", 0, request);
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.SET_COOKIE, clearCookie.toString())
                .body(Map.of("message", "Sesión finalizada exitosamente. Token revocado."));
    }

    private org.springframework.http.ResponseCookie buildSessionCookie(String token, long maxAgeSeconds, HttpServletRequest request) {
        boolean isHttps = false;
        if (request != null) {
            String proto = request.getHeader("X-Forwarded-Proto");
            isHttps = request.isSecure() || "https".equalsIgnoreCase(proto);
        }
        return org.springframework.http.ResponseCookie.from(JwtAuthenticationFilter.AUTH_COOKIE_NAME, token)
                .httpOnly(true)
                .secure(isHttps)
                .path("/")
                .maxAge(maxAgeSeconds)
                .sameSite("Lax")
                .build();
    }

    private String extractTokenFromRequest(HttpServletRequest request) {
        if (request == null) return null;
        String bearerToken = request.getHeader("Authorization");
        if (bearerToken != null && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        jakarta.servlet.http.Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (jakarta.servlet.http.Cookie cookie : cookies) {
                if (JwtAuthenticationFilter.AUTH_COOKIE_NAME.equals(cookie.getName())
                        && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    private String extractClientIp(HttpServletRequest request) {
        if (request == null) return "unknown";
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }
}
