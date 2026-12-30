package com.smakbot.core.infrastructure.adapter.in.web;

import com.smakbot.core.application.engine.TenantStrategyResolver;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.ProductRepositoryPort;
import com.smakbot.core.domain.ports.out.TenantCommercialPolicyPort;
import com.smakbot.core.domain.ports.out.TenantRepositoryPort;
import com.smakbot.core.infrastructure.persistence.entity.MarketingAttributionEntity;
import com.smakbot.core.infrastructure.persistence.entity.TenantMarketingConfigEntity;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataMarketingAttributionRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataTenantMarketingConfigRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Endpoints públicos (sin JWT) para plantillas web estáticas desplegadas en Cloudflare Pages.
 * Expone catálogo activo, zonas de entrega, configuración de píxeles y captura de atribución UTM.
 */
@RestController
@RequestMapping("/api/v1/public/tenants/{tenantId}")
@Tag(name = "Public Storefront", description = "Catálogo público, zonas de entrega y atribución UTM para sitios estáticos")
public class PublicStorefrontController {

    private final TenantRepositoryPort tenantRepo;
    private final ProductRepositoryPort productRepo;
    private final SpringDataTenantMarketingConfigRepository marketingConfigRepo;
    private final SpringDataMarketingAttributionRepository attributionRepo;
    private final TenantStrategyResolver strategyResolver;

    public PublicStorefrontController(
            TenantRepositoryPort tenantRepo,
            ProductRepositoryPort productRepo,
            SpringDataTenantMarketingConfigRepository marketingConfigRepo,
            SpringDataMarketingAttributionRepository attributionRepo,
            TenantStrategyResolver strategyResolver) {
        this.tenantRepo = tenantRepo;
        this.productRepo = productRepo;
        this.marketingConfigRepo = marketingConfigRepo;
        this.attributionRepo = attributionRepo;
        this.strategyResolver = strategyResolver;
    }

    @GetMapping("/storefront")
    @Operation(summary = "Obtener configuración pública, catálogo y tracking del tenant")
    public ResponseEntity<Map<String, Object>> getStorefront(@PathVariable("tenantId") String tenantId) {
        Optional<Tenant> tenantOpt = tenantRepo.findById(tenantId).filter(Tenant::active);
        if (tenantOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Tenant tenant = tenantOpt.get();
        TenantCommercialPolicyPort policy = strategyResolver.policyFor(tenant);
        List<Product> products = productRepo.findActiveByTenant(tenantId);
        TenantMarketingConfigEntity mkt = marketingConfigRepo.findById(tenantId).orElse(null);

        List<Map<String, Object>> catalogDtos = products.stream().map(p -> {
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("sku", p.sku());
            dto.put("name", p.name());
            dto.put("description", p.description() != null ? p.description() : "");
            dto.put("regularPrice", p.regularPrice());
            dto.put("salePrice", p.salePrice());
            dto.put("formattedPrice", policy.formatMoney(tenant, p.salePrice()));
            dto.put("inStock", p.inStock());
            dto.put("stock", p.stock());
            dto.put("dimensions", policy.formatDimensions(tenant, p.dimensions()));
            dto.put("weightLimit", policy.formatWeight(tenant, p.weightLimit()));
            dto.put("colors", p.colors());
            dto.put("category", p.category());
            dto.put("images", p.images());
            dto.put("verticalAttributes", p.verticalAttributes());
            return dto;
        }).toList();

        Map<String, Object> marketingDto = new LinkedHashMap<>();
        marketingDto.put("trackingEnabled", mkt != null && mkt.isTrackingEnabled());
        marketingDto.put("consentRequired", mkt == null || mkt.isConsentRequired());
        marketingDto.put("googleAnalyticsId", mkt != null ? mkt.getGoogleAnalyticsId() : null);
        marketingDto.put("metaPixelId", mkt != null ? mkt.getMetaPixelId() : null);
        marketingDto.put("googleAdsId", mkt != null ? mkt.getGoogleAdsId() : null);

        Map<String, Object> tenantDto = new LinkedHashMap<>();
        tenantDto.put("id", tenant.id());
        tenantDto.put("name", tenant.name());
        tenantDto.put("country", tenant.country());
        tenantDto.put("currency", tenant.effectiveCurrencyCode());
        tenantDto.put("vertical", tenant.vertical());
        tenantDto.put("businessType", tenant.businessType());
        tenantDto.put("phoneContact", tenant.phoneContact());
        tenantDto.put("whatsappDigits", tenant.phoneDigits());
        tenantDto.put("depositPercent", tenant.depositPercent());
        tenantDto.put("minLeadDays", tenant.minLeadDays());
        tenantDto.put("maxDailyOrders", tenant.maxDailyOrders());
        tenantDto.put("deliveryZones", tenant.deliveryZones());
        tenantDto.put("privacyPolicyUrl", tenant.privacyPolicyUrl() != null ? tenant.privacyPolicyUrl() : "#privacidad");

        return ResponseEntity.ok(Map.of(
                "tenant", tenantDto,
                "marketing", marketingDto,
                "products", catalogDtos
        ));
    }

    @PostMapping("/attribution")
    @Operation(summary = "Registrar atribución UTM de sesión visitante")
    public ResponseEntity<Map<String, Object>> recordAttribution(
            @PathVariable("tenantId") String tenantId,
            @RequestBody Map<String, String> payload) {
        if (tenantRepo.findById(tenantId).filter(Tenant::active).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        String sessionId = payload.getOrDefault("sessionId", "").trim();
        if (sessionId.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "sessionId es obligatorio"));
        }
        MarketingAttributionEntity entity = new MarketingAttributionEntity();
        entity.setTenantId(tenantId);
        entity.setSessionId(sessionId);
        entity.setUtmSource(trimOrNull(payload.get("utmSource")));
        entity.setUtmMedium(trimOrNull(payload.get("utmMedium")));
        entity.setUtmCampaign(trimOrNull(payload.get("utmCampaign")));
        entity.setUtmContent(trimOrNull(payload.get("utmContent")));
        entity.setUtmTerm(trimOrNull(payload.get("utmTerm")));
        entity.setLandingPage(trimOrNull(payload.get("landingPage")));
        entity.setReferrer(trimOrNull(payload.get("referrer")));
        entity.setFbclid(trimOrNull(payload.get("fbclid")));
        entity.setGclid(trimOrNull(payload.get("gclid")));
        MarketingAttributionEntity saved = attributionRepo.save(entity);
        return ResponseEntity.ok(Map.of("id", saved.getId(), "sessionId", saved.getSessionId()));
    }

    private String trimOrNull(String s) {
        return (s != null && !s.isBlank()) ? s.trim() : null;
    }
}
