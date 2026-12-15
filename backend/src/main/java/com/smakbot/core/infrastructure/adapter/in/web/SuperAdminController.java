package com.smakbot.core.infrastructure.adapter.in.web;

import com.smakbot.core.domain.exception.BusinessRuleException;
import com.smakbot.core.domain.exception.ResourceNotFoundException;
import com.smakbot.core.infrastructure.adapter.in.web.dto.SuperAdminDtos.*;
import com.smakbot.core.infrastructure.config.security.JwtAuthenticationFilter;
import com.smakbot.core.infrastructure.config.security.TenantSecurityContext;
import com.smakbot.core.infrastructure.persistence.entity.TenantEntity;
import com.smakbot.core.infrastructure.persistence.entity.UserEntity;
import com.smakbot.core.infrastructure.persistence.entity.WhatsAppConfigEntity;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataChatSessionRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataOrderRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataProductRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataTenantRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataUserRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataWhatsAppConfigRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/admin/super")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@Tag(name = "Super Admin SaaS Console", description = "Gestión global de Tenants, Usuarios, canales WhatsApp y Métricas SaaS (Exclusivo ROLE_SUPER_ADMIN)")
public class SuperAdminController {

    private static final Logger log = LoggerFactory.getLogger(SuperAdminController.class);
    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9_-]{1,48}$");
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9._%+@-]{3,80}$");

    private final SpringDataTenantRepository tenantRepository;
    private final SpringDataUserRepository userRepository;
    private final SpringDataProductRepository productRepository;
    private final SpringDataOrderRepository orderRepository;
    private final SpringDataChatSessionRepository chatSessionRepository;
    private final SpringDataWhatsAppConfigRepository whatsAppConfigRepository;
    private final PasswordEncoder passwordEncoder;

    public SuperAdminController(
            SpringDataTenantRepository tenantRepository,
            SpringDataUserRepository userRepository,
            SpringDataProductRepository productRepository,
            SpringDataOrderRepository orderRepository,
            SpringDataChatSessionRepository chatSessionRepository,
            SpringDataWhatsAppConfigRepository whatsAppConfigRepository,
            PasswordEncoder passwordEncoder) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
        this.chatSessionRepository = chatSessionRepository;
        this.whatsAppConfigRepository = whatsAppConfigRepository;
        this.passwordEncoder = passwordEncoder;
    }

    // =========================================================================
    // 1. MÉTRICAS GLOBALES SAAS
    // =========================================================================
    @GetMapping("/metrics")
    @Operation(summary = "Métricas globales del SaaS y desglose por tenant")
    public ResponseEntity<GlobalMetricsDto> getGlobalMetrics() {
        TenantSecurityContext.requireSuperAdmin();

        List<TenantEntity> allTenants = tenantRepository.findAll();
        Set<String> waTenantIds = whatsAppConfigRepository.findAll().stream()
                .map(WhatsAppConfigEntity::getTenantId)
                .collect(Collectors.toSet());

        List<TenantMetricDto> perTenant = new ArrayList<>();
        long activeTenants = 0;
        long totalProducts = 0;
        long totalOrders = 0;
        long totalSessions = 0;
        BigDecimal totalRevenue = BigDecimal.ZERO;

        for (TenantEntity t : allTenants) {
            if (t.isActive()) activeTenants++;
            String tid = t.getId();
            long prodCount = productRepository.countByTenantId(tid);
            long activeProdCount = productRepository.countByTenantIdAndActiveTrue(tid);
            long userCount = userRepository.countByTenantId(tid);
            long orderCount = orderRepository.countByTenantId(tid);
            long cancelledCount = orderRepository.countByTenantIdAndStatusIgnoreCase(tid, "CANCELADO");
            BigDecimal revenue = orderRepository.sumConfirmedRevenueByTenantId(tid);
            if (revenue == null) revenue = BigDecimal.ZERO;
            long sessions = chatSessionRepository.countByTenantId(tid);
            OffsetDateTime lastOrderAt = orderRepository.findLastOrderAtByTenantId(tid);
            boolean waConfigured = waTenantIds.contains(tid);

            totalProducts += prodCount;
            totalOrders += orderCount;
            totalSessions += sessions;
            totalRevenue = totalRevenue.add(revenue);

            perTenant.add(new TenantMetricDto(
                    tid,
                    t.getName(),
                    t.getBusinessType(),
                    t.getCurrency() != null ? t.getCurrency() : "L.",
                    t.isActive(),
                    prodCount,
                    activeProdCount,
                    userCount,
                    orderCount,
                    cancelledCount,
                    revenue,
                    sessions,
                    waConfigured,
                    lastOrderAt
            ));
        }

        perTenant.sort(Comparator.comparing(TenantMetricDto::active).reversed()
                .thenComparing(TenantMetricDto::orderCount, Comparator.reverseOrder()));

        long totalUsers = userRepository.count();
        long activeUsers = userRepository.countByActiveTrue();

        return ResponseEntity.ok(new GlobalMetricsDto(
                allTenants.size(),
                activeTenants,
                allTenants.size() - activeTenants,
                totalUsers,
                activeUsers,
                totalProducts,
                totalOrders,
                totalRevenue,
                totalSessions,
                waTenantIds.size(),
                perTenant
        ));
    }

    // =========================================================================
    // 2. CRUD DE TENANTS (COMERCIOS / CLIENTES SAAS)
    // =========================================================================
    @GetMapping("/tenants")
    @Operation(summary = "Listar todos los tenants (activos y suspendidos) con estadísticas")
    public ResponseEntity<List<TenantSummaryDto>> listAllTenants() {
        TenantSecurityContext.requireSuperAdmin();

        Set<String> waTenantIds = whatsAppConfigRepository.findAll().stream()
                .map(WhatsAppConfigEntity::getTenantId)
                .collect(Collectors.toSet());

        List<TenantSummaryDto> list = tenantRepository.findAll().stream()
                .sorted(Comparator.comparing(TenantEntity::isActive).reversed()
                        .thenComparing(TenantEntity::getName, String.CASE_INSENSITIVE_ORDER))
                .map(t -> mapTenantSummary(t, waTenantIds.contains(t.getId())))
                .toList();
        return ResponseEntity.ok(list);
    }

    @PostMapping("/tenants")
    @Transactional
    @Operation(summary = "Dar de alta un nuevo tenant (opcionalmente con su usuario Tenant Admin inicial)")
    public ResponseEntity<TenantSummaryDto> createTenant(@RequestBody UpsertTenantRequest req) {
        TenantSecurityContext.requireSuperAdmin();

        if (req == null || req.id() == null || req.id().isBlank() || req.name() == null || req.name().isBlank()) {
            throw new IllegalArgumentException("El ID (slug) y el nombre del comercio son obligatorios.");
        }

        String slug = req.id().trim().toLowerCase(Locale.ROOT);
        if (!SLUG_PATTERN.matcher(slug).matches()) {
            throw new IllegalArgumentException("El ID del tenant debe contener solo minúsculas, números, guiones o guiones bajos (2 a 49 caracteres).");
        }
        if (tenantRepository.existsById(slug)) {
            throw new BusinessRuleException("Ya existe un comercio registrado con el ID: " + slug);
        }

        TenantEntity entity = new TenantEntity();
        entity.setId(slug);
        entity.setName(req.name().trim());
        entity.setCountry(nonBlankOrDefault(req.country(), "HN"));
        entity.setCurrency(nonBlankOrDefault(req.currency(), "L."));
        entity.setPhoneContact(req.phoneContact() != null ? req.phoneContact().trim() : null);
        entity.setActive(req.active() == null || req.active());
        entity.setBusinessType(nonBlankOrDefault(req.businessType(), "Comercio General"));
        entity.setBotPersona(req.botPersona() != null && !req.botPersona().isBlank()
                ? req.botPersona().trim()
                : "Eres el asesor comercial oficial de " + req.name().trim() + ". Atiende con amabilidad, precisión y texto plano limpio.");
        entity.setScopePolicy(req.scopePolicy() != null && !req.scopePolicy().isBlank()
                ? req.scopePolicy().trim()
                : "Responde únicamente con el catálogo real y las políticas oficiales de " + req.name().trim() + ".");
        entity.setOrderPrefix(nonBlankOrDefault(req.orderPrefix(), slug.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "").substring(0, Math.min(6, slug.length())) + "-ORD"));

        TenantEntity saved = tenantRepository.save(entity);

        // Alta opcional del usuario administrador inicial del comercio
        if (req.initialAdminUsername() != null && !req.initialAdminUsername().isBlank()) {
            String initUser = req.initialAdminUsername().trim();
            if (!USERNAME_PATTERN.matcher(initUser).matches()) {
                throw new IllegalArgumentException("El nombre de usuario inicial debe tener 3-60 caracteres alfanuméricos (._-).");
            }
            if (userRepository.existsByUsernameIgnoreCase(initUser)) {
                throw new BusinessRuleException("El usuario '" + initUser + "' ya existe en la base de datos.");
            }
            if (req.initialAdminPassword() == null || req.initialAdminPassword().trim().length() < 8) {
                throw new IllegalArgumentException("La contraseña del usuario inicial debe tener al menos 8 caracteres.");
            }

            UserEntity adminUser = new UserEntity();
            adminUser.setUsername(initUser);
            adminUser.setPasswordHash(passwordEncoder.encode(req.initialAdminPassword().trim()));
            adminUser.setFullName(nonBlankOrDefault(req.initialAdminFullName(), "Administrador " + saved.getName()));
            adminUser.setRole("ROLE_TENANT_ADMIN");
            adminUser.setTenantId(saved.getId());
            adminUser.setActive(true);
            userRepository.save(adminUser);
        }

        log.info("Super Admin creó el tenant '{}' ({})", saved.getId(), saved.getName());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mapTenantSummary(saved, whatsAppConfigRepository.existsById(saved.getId())));
    }

    @PutMapping("/tenants/{id}")
    @Transactional
    @Operation(summary = "Actualizar configuración comercial y de IA de un tenant")
    public ResponseEntity<TenantSummaryDto> updateTenant(
            @PathVariable("id") String id,
            @RequestBody UpsertTenantRequest req) {
        TenantSecurityContext.requireSuperAdmin();

        TenantEntity entity = tenantRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant no encontrado: " + id));

        if (req.name() != null && !req.name().isBlank()) entity.setName(req.name().trim());
        if (req.country() != null) entity.setCountry(req.country().trim());
        if (req.currency() != null) entity.setCurrency(req.currency().trim());
        if (req.phoneContact() != null) entity.setPhoneContact(req.phoneContact().trim());
        if (req.active() != null) entity.setActive(req.active());
        if (req.businessType() != null) entity.setBusinessType(req.businessType().trim());
        if (req.botPersona() != null) entity.setBotPersona(req.botPersona().trim());
        if (req.scopePolicy() != null) entity.setScopePolicy(req.scopePolicy().trim());
        if (req.orderPrefix() != null && !req.orderPrefix().isBlank()) entity.setOrderPrefix(req.orderPrefix().trim());

        TenantEntity saved = tenantRepository.save(entity);
        return ResponseEntity.ok(mapTenantSummary(saved, whatsAppConfigRepository.existsById(saved.getId())));
    }

    @PatchMapping("/tenants/{id}/status")
    @Transactional
    @Operation(summary = "Activar o suspender un tenant (pausa inmediatamente el acceso y el chatbot)")
    public ResponseEntity<TenantSummaryDto> toggleTenantStatus(
            @PathVariable("id") String id,
            @RequestBody TenantStatusRequest req) {
        TenantSecurityContext.requireSuperAdmin();

        TenantEntity entity = tenantRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant no encontrado: " + id));
        entity.setActive(req.active());
        TenantEntity saved = tenantRepository.save(entity);
        log.info("Super Admin cambió estatus de tenant '{}' -> active={}", id, req.active());
        return ResponseEntity.ok(mapTenantSummary(saved, whatsAppConfigRepository.existsById(saved.getId())));
    }

    @GetMapping("/tenants/{id}/whatsapp")
    @Operation(summary = "Consultar configuración de WhatsApp Meta de un tenant (con token enmascarado)")
    public ResponseEntity<WhatsAppConfigViewDto> getTenantWhatsAppConfig(@PathVariable("id") String id) {
        TenantSecurityContext.requireSuperAdmin();
        if (!tenantRepository.existsById(id)) {
            throw new ResourceNotFoundException("Tenant no encontrado: " + id);
        }
        return whatsAppConfigRepository.findById(id)
                .map(wa -> ResponseEntity.ok(new WhatsAppConfigViewDto(
                        wa.getTenantId(),
                        wa.getPhoneNumberId(),
                        wa.getWabaId(),
                        maskSecret(wa.getAccessToken()),
                        wa.getVerifyToken(),
                        wa.getAppSecret() != null && !wa.getAppSecret().isBlank(),
                        true
                )))
                .orElseGet(() -> ResponseEntity.ok(new WhatsAppConfigViewDto(
                        id, "", "", "", "", false, false
                )));
    }

    @PutMapping("/tenants/{id}/whatsapp")
    @Transactional
    @Operation(summary = "Configurar o actualizar canal WhatsApp Cloud API de un tenant")
    public ResponseEntity<WhatsAppConfigViewDto> saveTenantWhatsAppConfig(
            @PathVariable("id") String id,
            @RequestBody WhatsAppConfigRequest req) {
        TenantSecurityContext.requireSuperAdmin();
        if (!tenantRepository.existsById(id)) {
            throw new ResourceNotFoundException("Tenant no encontrado: " + id);
        }
        if (req == null || req.phoneNumberId() == null || req.phoneNumberId().isBlank()
                || req.verifyToken() == null || req.verifyToken().isBlank()) {
            throw new IllegalArgumentException("Phone Number ID y Verify Token son obligatorios.");
        }

        WhatsAppConfigEntity wa = whatsAppConfigRepository.findById(id).orElseGet(() -> {
            WhatsAppConfigEntity n = new WhatsAppConfigEntity();
            n.setTenantId(id);
            return n;
        });

        wa.setPhoneNumberId(req.phoneNumberId().trim());
        wa.setWabaId(req.wabaId() != null ? req.wabaId().trim() : null);
        wa.setVerifyToken(req.verifyToken().trim());
        if (req.accessToken() != null && !req.accessToken().isBlank()) {
            wa.setAccessToken(req.accessToken().trim());
        } else if (wa.getAccessToken() == null || wa.getAccessToken().isBlank()) {
            throw new IllegalArgumentException("El Access Token permanente de Meta es obligatorio al registrar el canal.");
        }
        if (req.appSecret() != null && !req.appSecret().isBlank()) {
            wa.setAppSecret(req.appSecret().trim());
        }

        WhatsAppConfigEntity saved = whatsAppConfigRepository.save(wa);
        return ResponseEntity.ok(new WhatsAppConfigViewDto(
                saved.getTenantId(),
                saved.getPhoneNumberId(),
                saved.getWabaId(),
                maskSecret(saved.getAccessToken()),
                saved.getVerifyToken(),
                saved.getAppSecret() != null && !saved.getAppSecret().isBlank(),
                true
        ));
    }

    // =========================================================================
    // 3. CRUD DE USUARIOS (app_users)
    // =========================================================================
    @GetMapping("/users")
    @Operation(summary = "Listar todos los usuarios del sistema (filtrable por tenantId)")
    public ResponseEntity<List<UserSummaryDto>> listUsers(
            @RequestParam(value = "tenantId", required = false) String tenantId) {
        TenantSecurityContext.requireSuperAdmin();

        Map<String, String> tenantNames = tenantRepository.findAll().stream()
                .collect(Collectors.toMap(TenantEntity::getId, TenantEntity::getName, (a, b) -> a));

        List<UserEntity> users = (tenantId != null && !tenantId.isBlank())
                ? userRepository.findByTenantIdOrderByUsernameAsc(tenantId.trim())
                : userRepository.findAllByOrderByCreatedAtDesc();

        List<UserSummaryDto> dtos = users.stream()
                .map(u -> mapUserSummary(u, tenantNames))
                .toList();
        return ResponseEntity.ok(dtos);
    }

    @PostMapping("/users")
    @Transactional
    @Operation(summary = "Crear un nuevo usuario (Super Admin o Tenant Admin) persistido con BCrypt")
    public ResponseEntity<UserSummaryDto> createUser(@RequestBody CreateUserRequest req) {
        TenantSecurityContext.requireSuperAdmin();

        if (req == null || req.username() == null || req.username().isBlank()
                || req.password() == null || req.password().isBlank()
                || req.fullName() == null || req.fullName().isBlank()) {
            throw new IllegalArgumentException("Usuario, contraseña y nombre completo son obligatorios.");
        }

        String cleanUsername = req.username().trim();
        if (!USERNAME_PATTERN.matcher(cleanUsername).matches()) {
            throw new IllegalArgumentException("El username debe tener entre 3 y 60 caracteres (letras, números, punto, guión o guión bajo).");
        }
        if (userRepository.existsByUsernameIgnoreCase(cleanUsername)) {
            throw new BusinessRuleException("Ya existe un usuario con el nombre: " + cleanUsername);
        }
        if (req.password().trim().length() < 8) {
            throw new IllegalArgumentException("La contraseña debe tener al menos 8 caracteres.");
        }

        String normalizedRole = normalizeRole(req.role());
        String assignedTenant = null;
        if ("ROLE_TENANT_ADMIN".equals(normalizedRole)) {
            if (req.tenantId() == null || req.tenantId().isBlank()) {
                throw new IllegalArgumentException("Todo usuario ROLE_TENANT_ADMIN debe tener un comercio (tenantId) asignado.");
            }
            assignedTenant = req.tenantId().trim();
            if (!tenantRepository.existsById(assignedTenant)) {
                throw new ResourceNotFoundException("El comercio asignado no existe: " + assignedTenant);
            }
        } else if (req.tenantId() != null && !req.tenantId().isBlank()) {
            assignedTenant = req.tenantId().trim();
        }

        UserEntity entity = new UserEntity();
        entity.setUsername(cleanUsername);
        entity.setPasswordHash(passwordEncoder.encode(req.password().trim()));
        entity.setFullName(req.fullName().trim());
        entity.setRole(normalizedRole);
        entity.setTenantId(assignedTenant);
        entity.setActive(req.active() == null || req.active());

        UserEntity saved = userRepository.save(entity);
        log.info("Super Admin creó usuario '{}' con rol '{}' para tenant '{}'", saved.getUsername(), saved.getRole(), saved.getTenantId());

        Map<String, String> tenantNames = tenantRepository.findAll().stream()
                .collect(Collectors.toMap(TenantEntity::getId, TenantEntity::getName, (a, b) -> a));
        return ResponseEntity.status(HttpStatus.CREATED).body(mapUserSummary(saved, tenantNames));
    }

    @PutMapping("/users/{id}")
    @Transactional
    @Operation(summary = "Actualizar perfil, rol, tenant asignado o estado de un usuario")
    public ResponseEntity<UserSummaryDto> updateUser(
            @PathVariable("id") UUID id,
            @RequestBody UpdateUserRequest req) {
        JwtAuthenticationFilter.AuthenticatedUser currentAdmin = TenantSecurityContext.requireSuperAdmin();

        UserEntity user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + id));

        boolean isSelf = user.getUsername().equalsIgnoreCase(currentAdmin.username());

        if (req.fullName() != null && !req.fullName().isBlank()) {
            user.setFullName(req.fullName().trim());
        }
        if (req.role() != null && !req.role().isBlank()) {
            String newRole = normalizeRole(req.role());
            if (isSelf && !"ROLE_SUPER_ADMIN".equals(newRole)) {
                throw new BusinessRuleException("No puedes degradar tu propio rol de Super Administrador.");
            }
            user.setRole(newRole);
        }
        if ("ROLE_TENANT_ADMIN".equals(user.getRole())) {
            String targetTenant = (req.tenantId() != null && !req.tenantId().isBlank())
                    ? req.tenantId().trim()
                    : user.getTenantId();
            if (targetTenant == null || targetTenant.isBlank() || !tenantRepository.existsById(targetTenant)) {
                throw new IllegalArgumentException("Un usuario ROLE_TENANT_ADMIN requiere un tenantId válido.");
            }
            user.setTenantId(targetTenant);
        } else {
            user.setTenantId(req.tenantId() != null && !req.tenantId().isBlank() ? req.tenantId().trim() : null);
        }

        if (req.active() != null) {
            if (isSelf && !req.active()) {
                throw new BusinessRuleException("No puedes desactivar tu propia cuenta de Super Administrador.");
            }
            user.setActive(req.active());
        }

        UserEntity saved = userRepository.save(user);
        Map<String, String> tenantNames = tenantRepository.findAll().stream()
                .collect(Collectors.toMap(TenantEntity::getId, TenantEntity::getName, (a, b) -> a));
        return ResponseEntity.ok(mapUserSummary(saved, tenantNames));
    }

    @PatchMapping("/users/{id}/password")
    @Transactional
    @Operation(summary = "Restablecer contraseña de un usuario (encriptada con BCrypt)")
    public ResponseEntity<Map<String, String>> resetUserPassword(
            @PathVariable("id") UUID id,
            @RequestBody ResetPasswordRequest req) {
        TenantSecurityContext.requireSuperAdmin();

        if (req == null || req.newPassword() == null || req.newPassword().trim().length() < 8) {
            throw new IllegalArgumentException("La nueva contraseña debe tener al menos 8 caracteres.");
        }
        UserEntity user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + id));

        user.setPasswordHash(passwordEncoder.encode(req.newPassword().trim()));
        userRepository.save(user);
        log.info("Super Admin restableció la contraseña del usuario '{}'", user.getUsername());
        return ResponseEntity.ok(Map.of("message", "Contraseña restablecida exitosamente para " + user.getUsername()));
    }

    @PatchMapping("/users/{id}/status")
    @Transactional
    @Operation(summary = "Activar o desactivar acceso de un usuario")
    public ResponseEntity<UserSummaryDto> toggleUserStatus(
            @PathVariable("id") UUID id,
            @RequestBody UserStatusRequest req) {
        JwtAuthenticationFilter.AuthenticatedUser currentAdmin = TenantSecurityContext.requireSuperAdmin();

        UserEntity user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + id));
        if (user.getUsername().equalsIgnoreCase(currentAdmin.username()) && !req.active()) {
            throw new BusinessRuleException("No puedes desactivar tu propia cuenta de Super Administrador.");
        }

        user.setActive(req.active());
        UserEntity saved = userRepository.save(user);
        Map<String, String> tenantNames = tenantRepository.findAll().stream()
                .collect(Collectors.toMap(TenantEntity::getId, TenantEntity::getName, (a, b) -> a));
        return ResponseEntity.ok(mapUserSummary(saved, tenantNames));
    }

    @DeleteMapping("/users/{id}")
    @Transactional
    @Operation(summary = "Eliminar usuario del sistema")
    public ResponseEntity<Void> deleteUser(@PathVariable("id") UUID id) {
        JwtAuthenticationFilter.AuthenticatedUser currentAdmin = TenantSecurityContext.requireSuperAdmin();

        UserEntity user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + id));
        if (user.getUsername().equalsIgnoreCase(currentAdmin.username())) {
            throw new BusinessRuleException("No puedes eliminar tu propia cuenta activa.");
        }

        userRepository.delete(user);
        log.info("Super Admin eliminó al usuario '{}'", user.getUsername());
        return ResponseEntity.noContent().build();
    }

    // =========================================================================
    // HELPERS
    // =========================================================================
    private TenantSummaryDto mapTenantSummary(TenantEntity t, boolean waConfigured) {
        String tid = t.getId();
        return new TenantSummaryDto(
                tid,
                t.getName(),
                t.getCountry(),
                t.getCurrency(),
                t.getPhoneContact(),
                t.isActive(),
                t.getBusinessType(),
                t.getBotPersona(),
                t.getScopePolicy(),
                t.getOrderPrefix(),
                productRepository.countByTenantId(tid),
                productRepository.countByTenantIdAndActiveTrue(tid),
                userRepository.countByTenantId(tid),
                orderRepository.countByTenantId(tid),
                chatSessionRepository.countByTenantId(tid),
                waConfigured,
                t.getCreatedAt(),
                t.getUpdatedAt()
        );
    }

    private UserSummaryDto mapUserSummary(UserEntity u, Map<String, String> tenantNames) {
        String tName = u.getTenantId() != null ? tenantNames.getOrDefault(u.getTenantId(), u.getTenantId()) : "Global (Todos)";
        return new UserSummaryDto(
                u.getId(),
                u.getUsername(),
                u.getFullName(),
                u.getRole(),
                u.getTenantId(),
                tName,
                u.isActive(),
                u.getCreatedAt(),
                u.getUpdatedAt()
        );
    }

    private String normalizeRole(String role) {
        if (role == null || role.isBlank()) {
            return "ROLE_TENANT_ADMIN";
        }
        String upper = role.trim().toUpperCase(Locale.ROOT);
        if ("SUPER_ADMIN".equals(upper) || "ROLE_SUPER_ADMIN".equals(upper)) {
            return "ROLE_SUPER_ADMIN";
        }
        if ("TENANT_ADMIN".equals(upper) || "ROLE_TENANT_ADMIN".equals(upper)) {
            return "ROLE_TENANT_ADMIN";
        }
        throw new IllegalArgumentException("Rol inválido: " + role + ". Valores permitidos: ROLE_SUPER_ADMIN, ROLE_TENANT_ADMIN.");
    }

    private String nonBlankOrDefault(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value.trim() : fallback;
    }

    private String maskSecret(String secret) {
        if (secret == null || secret.isBlank()) return "";
        if (secret.length() <= 8) return "********";
        return secret.substring(0, 4) + "••••••••" + secret.substring(secret.length() - 4);
    }
}
