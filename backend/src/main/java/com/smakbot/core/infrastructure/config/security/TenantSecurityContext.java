package com.smakbot.core.infrastructure.config.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/**
 * Resuelve de forma segura el tenant autorizado a partir del Principal autenticado en el JWT.
 * Regla de aislamiento multi-tenant (anti-IDOR):
 * - ROLE_TENANT_ADMIN: SIEMPRE queda confinado a su propio tenantId firmado en el JWT (ignora X-Tenant-ID).
 * - ROLE_SUPER_ADMIN: Puede operar sobre cualquier tenant indicado en X-Tenant-ID.
 */
public final class TenantSecurityContext {

    private static final String DEFAULT_TENANT = "smak";

    private TenantSecurityContext() {
    }

    public static Optional<JwtAuthenticationFilter.AuthenticatedUser> getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()
                && auth.getPrincipal() instanceof JwtAuthenticationFilter.AuthenticatedUser user) {
            return Optional.of(user);
        }
        return Optional.empty();
    }

    public static boolean isSuperAdmin() {
        return getCurrentUser().map(JwtAuthenticationFilter.AuthenticatedUser::isSuperAdmin).orElse(false);
    }

    /**
     * Resuelve el tenant efectivo autorizado para operaciones administrativas.
     * Previene suplantación de header X-Tenant-ID por parte de usuarios Tenant Admin.
     */
    public static String resolveAuthorizedTenantId(String requestedTenantId) {
        Optional<JwtAuthenticationFilter.AuthenticatedUser> userOpt = getCurrentUser();
        if (userOpt.isEmpty()) {
            // Solo para invocaciones internas o tests unitarios sin SecurityContext
            return (requestedTenantId != null && !requestedTenantId.isBlank())
                    ? requestedTenantId.trim()
                    : DEFAULT_TENANT;
        }

        JwtAuthenticationFilter.AuthenticatedUser user = userOpt.get();
        if (user.isSuperAdmin()) {
            if (requestedTenantId != null && !requestedTenantId.isBlank()) {
                return requestedTenantId.trim();
            }
            return (user.tenantId() != null && !user.tenantId().isBlank())
                    ? user.tenantId()
                    : DEFAULT_TENANT;
        }

        // Tenant Admin: estrictamente confinado a su tenant firmado en el JWT
        if (user.tenantId() == null || user.tenantId().isBlank()) {
            throw new AccessDeniedException("Usuario administrador sin tenant asignado.");
        }
        return user.tenantId().trim();
    }

    /**
     * Verifica que un recurso existente pertenezca al tenant autorizado del usuario actual.
     */
    public static void assertResourceBelongsToTenant(String resourceTenantId, String authorizedTenantId) {
        if (isSuperAdmin()) {
            return;
        }
        if (resourceTenantId == null || !resourceTenantId.equalsIgnoreCase(authorizedTenantId)) {
            throw new AccessDeniedException("No tiene permisos para acceder o modificar recursos de otro comercio.");
        }
    }

    public static JwtAuthenticationFilter.AuthenticatedUser requireSuperAdmin() {
        JwtAuthenticationFilter.AuthenticatedUser user = getCurrentUser()
                .orElseThrow(() -> new AccessDeniedException("Acceso restringido a Super Administrador."));
        if (!user.isSuperAdmin()) {
            throw new AccessDeniedException("Esta operación requiere privilegios de ROLE_SUPER_ADMIN.");
        }
        return user;
    }
}
