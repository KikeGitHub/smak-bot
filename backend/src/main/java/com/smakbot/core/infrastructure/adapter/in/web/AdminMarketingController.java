package com.smakbot.core.infrastructure.adapter.in.web;

import com.smakbot.core.application.service.TenantUsageMeteringService;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.TenantRepositoryPort;
import com.smakbot.core.infrastructure.config.security.TenantSecurityContext;
import com.smakbot.core.infrastructure.persistence.entity.MarketingAttributionEntity;
import com.smakbot.core.infrastructure.persistence.entity.TenantMarketingConfigEntity;
import com.smakbot.core.infrastructure.persistence.entity.TenantMonthlyUsageEntity;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataMarketingAttributionRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataTenantMarketingConfigRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Panel Admin: Configuración de Marketing (GA4, Meta Pixel, Google Ads), atribuciones UTM
 * y monitoreo de consumo mensual de IA por tenant.
 */
@RestController
@RequestMapping("/api/v1/admin/marketing")
@Tag(name = "Admin Marketing & Metering", description = "Configuración de analítica, atribución UTM y consumo IA por tenant")
public class AdminMarketingController {

    private final SpringDataTenantMarketingConfigRepository marketingConfigRepo;
    private final SpringDataMarketingAttributionRepository attributionRepo;
    private final TenantUsageMeteringService usageMeteringService;
    private final TenantRepositoryPort tenantRepo;

    public AdminMarketingController(
            SpringDataTenantMarketingConfigRepository marketingConfigRepo,
            SpringDataMarketingAttributionRepository attributionRepo,
            TenantUsageMeteringService usageMeteringService,
            TenantRepositoryPort tenantRepo) {
        this.marketingConfigRepo = marketingConfigRepo;
        this.attributionRepo = attributionRepo;
        this.usageMeteringService = usageMeteringService;
        this.tenantRepo = tenantRepo;
    }

    @GetMapping("/config")
    @Operation(summary = "Consultar configuración de GA4 / Meta Pixel / Google Ads del tenant")
    public ResponseEntity<Map<String, Object>> getConfig(
            @RequestHeader(value = "X-Tenant-ID", required = false) String requestedTenantId) {
        String tenantId = TenantSecurityContext.resolveAuthorizedTenantId(requestedTenantId);
        TenantMarketingConfigEntity cfg = marketingConfigRepo.findById(tenantId).orElseGet(() -> {
            TenantMarketingConfigEntity e = new TenantMarketingConfigEntity();
            e.setTenantId(tenantId);
            return e;
        });
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", tenantId);
        body.put("googleAnalyticsId", cfg.getGoogleAnalyticsId());
        body.put("metaPixelId", cfg.getMetaPixelId());
        body.put("googleAdsId", cfg.getGoogleAdsId());
        body.put("trackingEnabled", cfg.isTrackingEnabled());
        body.put("consentRequired", cfg.isConsentRequired());
        body.put("updatedAt", cfg.getUpdatedAt());
        return ResponseEntity.ok(body);
    }

    @PutMapping("/config")
    @Operation(summary = "Guardar configuración de marketing/tracking del tenant")
    public ResponseEntity<Map<String, Object>> saveConfig(
            @RequestHeader(value = "X-Tenant-ID", required = false) String requestedTenantId,
            @RequestBody Map<String, Object> req) {
        String tenantId = TenantSecurityContext.resolveAuthorizedTenantId(requestedTenantId);
        TenantMarketingConfigEntity entity = marketingConfigRepo.findById(tenantId).orElseGet(() -> {
            TenantMarketingConfigEntity e = new TenantMarketingConfigEntity();
            e.setTenantId(tenantId);
            return e;
        });
        entity.setGoogleAnalyticsId(asTrimmedString(req.get("googleAnalyticsId")));
        entity.setMetaPixelId(asTrimmedString(req.get("metaPixelId")));
        entity.setGoogleAdsId(asTrimmedString(req.get("googleAdsId")));
        if (req.containsKey("trackingEnabled")) {
            entity.setTrackingEnabled(Boolean.TRUE.equals(req.get("trackingEnabled")));
        }
        if (req.containsKey("consentRequired")) {
            entity.setConsentRequired(Boolean.TRUE.equals(req.get("consentRequired")));
        }
        TenantMarketingConfigEntity saved = marketingConfigRepo.save(entity);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", saved.getTenantId());
        body.put("googleAnalyticsId", saved.getGoogleAnalyticsId());
        body.put("metaPixelId", saved.getMetaPixelId());
        body.put("googleAdsId", saved.getGoogleAdsId());
        body.put("trackingEnabled", saved.isTrackingEnabled());
        body.put("consentRequired", saved.isConsentRequired());
        body.put("updatedAt", saved.getUpdatedAt());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/attributions")
    @Operation(summary = "Listar atribuciones UTM recientes del tenant")
    public ResponseEntity<List<MarketingAttributionEntity>> listAttributions(
            @RequestHeader(value = "X-Tenant-ID", required = false) String requestedTenantId) {
        String tenantId = TenantSecurityContext.resolveAuthorizedTenantId(requestedTenantId);
        return ResponseEntity.ok(attributionRepo.findTop100ByTenantIdOrderByCreatedAtDesc(tenantId));
    }

    @GetMapping("/usage")
    @Operation(summary = "Consultar consumo mensual de tokens de IA y tope del plan por tenant")
    public ResponseEntity<Map<String, Object>> getUsage(
            @RequestHeader(value = "X-Tenant-ID", required = false) String requestedTenantId) {
        String tenantId = TenantSecurityContext.resolveAuthorizedTenantId(requestedTenantId);
        Tenant tenant = tenantRepo.findById(tenantId).orElse(null);
        List<TenantMonthlyUsageEntity> history = usageMeteringService.getUsageHistory(tenantId);
        List<Map<String, Object>> rows = history.stream().map(u -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("yearMonth", u.getId().getYearMonth());
            row.put("promptTokens", u.getPromptTokens());
            row.put("completionTokens", u.getCompletionTokens());
            row.put("totalTokens", u.getTotalTokens());
            row.put("conversationsCount", u.getConversationsCount());
            row.put("whatsappMessagesCount", u.getWhatsappMessagesCount());
            row.put("updatedAt", u.getUpdatedAt());
            return row;
        }).toList();
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("tenantId", tenantId);
        resp.put("planTier", tenant != null ? tenant.planTier() : "PRO");
        resp.put("monthlyTokenLimit", tenant != null ? tenant.monthlyTokenLimit() : null);
        resp.put("currentYearMonth", usageMeteringService.currentYearMonth());
        resp.put("history", rows);
        return ResponseEntity.ok(resp);
    }

    private String asTrimmedString(Object v) {
        if (v == null) return null;
        String s = v.toString().trim();
        return s.isEmpty() ? null : s;
    }
}
