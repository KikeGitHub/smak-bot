package com.smakbot.core.infrastructure.adapter.in.web.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * DTOs del módulo Super Admin SaaS (gestión de Tenants, Usuarios, WhatsApp y Métricas Globales).
 */
public final class SuperAdminDtos {

    private SuperAdminDtos() {}

    public record TenantSummaryDto(
            String id,
            String name,
            String country,
            String currency,
            String phoneContact,
            boolean active,
            String businessType,
            String botPersona,
            String scopePolicy,
            String orderPrefix,
            long productCount,
            long activeProductCount,
            long userCount,
            long orderCount,
            long chatSessionCount,
            boolean whatsappConfigured,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {}

    public record UpsertTenantRequest(
            String id,
            String name,
            String country,
            String currency,
            String phoneContact,
            Boolean active,
            String businessType,
            String botPersona,
            String scopePolicy,
            String orderPrefix,
            // Opcional: crear administrador inicial en el alta del tenant
            String initialAdminUsername,
            String initialAdminPassword,
            String initialAdminFullName
    ) {}

    public record TenantStatusRequest(boolean active) {}

    public record WhatsAppConfigRequest(
            String phoneNumberId,
            String wabaId,
            String accessToken,
            String verifyToken,
            String appSecret
    ) {}

    public record WhatsAppConfigViewDto(
            String tenantId,
            String phoneNumberId,
            String wabaId,
            String accessTokenMasked,
            String verifyToken,
            boolean hasAppSecret,
            boolean configured
    ) {}

    public record UserSummaryDto(
            UUID id,
            String username,
            String fullName,
            String role,
            String tenantId,
            String tenantName,
            boolean active,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record CreateUserRequest(
            String username,
            String password,
            String fullName,
            String role,
            String tenantId,
            Boolean active
    ) {}

    public record UpdateUserRequest(
            String fullName,
            String role,
            String tenantId,
            Boolean active
    ) {}

    public record ResetPasswordRequest(String newPassword) {}

    public record UserStatusRequest(boolean active) {}

    public record TenantMetricDto(
            String tenantId,
            String tenantName,
            String businessType,
            String currency,
            boolean active,
            long productCount,
            long activeProductCount,
            long userCount,
            long orderCount,
            long cancelledOrderCount,
            BigDecimal confirmedRevenue,
            long chatSessionCount,
            boolean whatsappConfigured,
            OffsetDateTime lastOrderAt
    ) {}

    public record GlobalMetricsDto(
            long totalTenants,
            long activeTenants,
            long suspendedTenants,
            long totalUsers,
            long activeUsers,
            long totalProducts,
            long totalOrders,
            BigDecimal totalConfirmedRevenue,
            long totalChatSessions,
            long whatsappConfiguredTenants,
            List<TenantMetricDto> tenants
    ) {}
}
