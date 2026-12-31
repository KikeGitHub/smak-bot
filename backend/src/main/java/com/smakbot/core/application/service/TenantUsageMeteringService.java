package com.smakbot.core.application.service;

import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.infrastructure.persistence.entity.TenantMonthlyUsageEntity;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataTenantMonthlyUsageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * Control y medición mensual de consumo de tokens de IA, conversaciones y mensajes WhatsApp por tenant.
 * Permite aplicar degradación controlada de modelo (ej. gpt-4.1 -> gpt-4.1-mini) al alcanzar el tope mensual
 * sin detener ventas.
 */
@Service
public class TenantUsageMeteringService {

    private static final Logger log = LoggerFactory.getLogger(TenantUsageMeteringService.class);
    public static final String DOWNGRADE_MODEL = "gpt-4.1-mini";

    private final SpringDataTenantMonthlyUsageRepository usageRepo;

    @Autowired
    public TenantUsageMeteringService(SpringDataTenantMonthlyUsageRepository usageRepo) {
        this.usageRepo = usageRepo;
    }

    public String currentYearMonth() {
        return YearMonth.now(ZoneOffset.UTC).toString();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordAiUsage(String tenantId, long promptTokens, long completionTokens, long totalTokens, boolean isWhatsApp) {
        if (usageRepo == null || tenantId == null || tenantId.isBlank()) {
            return;
        }
        try {
            String ym = currentYearMonth();
            TenantMonthlyUsageEntity.UsageId id = new TenantMonthlyUsageEntity.UsageId(tenantId, ym);
            TenantMonthlyUsageEntity entity = usageRepo.findById(id)
                    .orElseGet(() -> new TenantMonthlyUsageEntity(tenantId, ym));
            entity.setPromptTokens(entity.getPromptTokens() + Math.max(0, promptTokens));
            entity.setCompletionTokens(entity.getCompletionTokens() + Math.max(0, completionTokens));
            entity.setTotalTokens(entity.getTotalTokens() + Math.max(0, totalTokens));
            entity.setConversationsCount(entity.getConversationsCount() + 1);
            if (isWhatsApp) {
                entity.setWhatsappMessagesCount(entity.getWhatsappMessagesCount() + 1);
            }
            usageRepo.save(entity);
        } catch (Exception ex) {
            log.warn("No se pudo persistir consumo mensual IA para tenant [{}]: {}", tenantId, ex.getMessage());
        }
    }

    /**
     * Resuelve el modelo efectivo para el turno actual: si el tenant tiene {@code monthlyTokenLimit}
     * configurado y ya alcanzó el 100%, degrada suavemente a {@code gpt-4.1-mini} para no cortar ventas.
     */
    @Transactional(readOnly = true)
    public String resolveEffectiveModel(Tenant tenant, String configuredModel) {
        if (usageRepo == null || tenant == null || tenant.monthlyTokenLimit() == null || tenant.monthlyTokenLimit() <= 0) {
            return configuredModel;
        }
        try {
            Optional<TenantMonthlyUsageEntity> currentOpt = usageRepo.findById(
                    new TenantMonthlyUsageEntity.UsageId(tenant.id(), currentYearMonth()));
            if (currentOpt.isPresent() && currentOpt.get().getTotalTokens() >= tenant.monthlyTokenLimit()) {
                log.warn("Tenant [{}] alcanzó tope mensual de tokens ({}/{}). Degradando modelo {} -> {}",
                        tenant.id(), currentOpt.get().getTotalTokens(), tenant.monthlyTokenLimit(),
                        configuredModel, DOWNGRADE_MODEL);
                return DOWNGRADE_MODEL;
            }
        } catch (Exception ex) {
            log.debug("Fallback al modelo configurado por error leyendo cuota mensual: {}", ex.getMessage());
        }
        return configuredModel;
    }

    @Transactional(readOnly = true)
    public List<TenantMonthlyUsageEntity> getUsageHistory(String tenantId) {
        if (usageRepo == null || tenantId == null || tenantId.isBlank()) {
            return List.of();
        }
        return usageRepo.findByIdTenantIdOrderByIdYearMonthDesc(tenantId);
    }
}
