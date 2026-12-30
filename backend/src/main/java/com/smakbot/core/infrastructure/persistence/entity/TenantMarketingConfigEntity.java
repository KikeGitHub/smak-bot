package com.smakbot.core.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;

@Entity
@Table(name = "tenant_marketing_configs")
public class TenantMarketingConfigEntity {

    @Id
    @Column(name = "tenant_id", length = 50)
    private String tenantId;

    @Column(name = "google_analytics_id", length = 64)
    private String googleAnalyticsId;

    @Column(name = "meta_pixel_id", length = 64)
    private String metaPixelId;

    @Column(name = "google_ads_id", length = 64)
    private String googleAdsId;

    @Column(name = "tracking_enabled", nullable = false)
    private boolean trackingEnabled = false;

    @Column(name = "consent_required", nullable = false)
    private boolean consentRequired = true;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    @PreUpdate
    public void touch() {
        updatedAt = OffsetDateTime.now();
    }

    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }
    public String getGoogleAnalyticsId() { return googleAnalyticsId; }
    public void setGoogleAnalyticsId(String googleAnalyticsId) { this.googleAnalyticsId = googleAnalyticsId; }
    public String getMetaPixelId() { return metaPixelId; }
    public void setMetaPixelId(String metaPixelId) { this.metaPixelId = metaPixelId; }
    public String getGoogleAdsId() { return googleAdsId; }
    public void setGoogleAdsId(String googleAdsId) { this.googleAdsId = googleAdsId; }
    public boolean isTrackingEnabled() { return trackingEnabled; }
    public void setTrackingEnabled(boolean trackingEnabled) { this.trackingEnabled = trackingEnabled; }
    public boolean isConsentRequired() { return consentRequired; }
    public void setConsentRequired(boolean consentRequired) { this.consentRequired = consentRequired; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
