package com.smakbot.core.infrastructure.persistence.entity;

import com.smakbot.core.domain.model.DeliveryZone;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "tenants")
public class TenantEntity {

    @Id
    @Column(length = 50)
    private String id;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(length = 10)
    private String country;

    @Column(length = 10)
    private String currency;

    @Column(name = "phone_contact", length = 50)
    private String phoneContact;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "business_type", length = 150)
    private String businessType;

    @Column(name = "bot_persona", columnDefinition = "TEXT")
    private String botPersona;

    @Column(name = "scope_policy", columnDefinition = "TEXT")
    private String scopePolicy;

    @Column(name = "order_prefix", length = 20)
    private String orderPrefix;

    @Column(name = "vertical", nullable = false, length = 40)
    private String vertical = "RETAIL_COD";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "delivery_zones_json", columnDefinition = "jsonb")
    private List<DeliveryZone> deliveryZones = new ArrayList<>();

    @Column(name = "deposit_percent", nullable = false)
    private int depositPercent = 0;

    @Column(name = "max_daily_orders")
    private Integer maxDailyOrders;

    @Column(name = "min_lead_days", nullable = false)
    private int minLeadDays = 0;

    @Column(name = "default_carrier", length = 80)
    private String defaultCarrier = "Cargo Expreso";

    @Column(name = "privacy_policy_url", columnDefinition = "TEXT")
    private String privacyPolicyUrl;

    @Column(name = "plan_tier", nullable = false, length = 30)
    private String planTier = "PRO";

    @Column(name = "monthly_token_limit")
    private Long monthlyTokenLimit;

    @Column(name = "created_at")
    private OffsetDateTime createdAt;

    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;

    @PrePersist
    public void onPrePersist() {
        if (createdAt == null) createdAt = OffsetDateTime.now();
        if (updatedAt == null) updatedAt = OffsetDateTime.now();
    }

    @PreUpdate
    public void onPreUpdate() {
        updatedAt = OffsetDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public String getPhoneContact() { return phoneContact; }
    public void setPhoneContact(String phoneContact) { this.phoneContact = phoneContact; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public String getBusinessType() { return businessType; }
    public void setBusinessType(String businessType) { this.businessType = businessType; }
    public String getBotPersona() { return botPersona; }
    public void setBotPersona(String botPersona) { this.botPersona = botPersona; }
    public String getScopePolicy() { return scopePolicy; }
    public void setScopePolicy(String scopePolicy) { this.scopePolicy = scopePolicy; }
    public String getOrderPrefix() { return orderPrefix; }
    public void setOrderPrefix(String orderPrefix) { this.orderPrefix = orderPrefix; }
    public String getVertical() { return vertical; }
    public void setVertical(String vertical) { this.vertical = (vertical != null && !vertical.isBlank()) ? vertical : "RETAIL_COD"; }
    public List<DeliveryZone> getDeliveryZones() { return deliveryZones; }
    public void setDeliveryZones(List<DeliveryZone> deliveryZones) { this.deliveryZones = deliveryZones != null ? deliveryZones : new ArrayList<>(); }
    public int getDepositPercent() { return depositPercent; }
    public void setDepositPercent(int depositPercent) { this.depositPercent = Math.max(0, Math.min(100, depositPercent)); }
    public Integer getMaxDailyOrders() { return maxDailyOrders; }
    public void setMaxDailyOrders(Integer maxDailyOrders) { this.maxDailyOrders = maxDailyOrders; }
    public int getMinLeadDays() { return minLeadDays; }
    public void setMinLeadDays(int minLeadDays) { this.minLeadDays = Math.max(0, minLeadDays); }
    public String getDefaultCarrier() { return defaultCarrier; }
    public void setDefaultCarrier(String defaultCarrier) { this.defaultCarrier = defaultCarrier; }
    public String getPrivacyPolicyUrl() { return privacyPolicyUrl; }
    public void setPrivacyPolicyUrl(String privacyPolicyUrl) { this.privacyPolicyUrl = privacyPolicyUrl; }
    public String getPlanTier() { return planTier; }
    public void setPlanTier(String planTier) { this.planTier = (planTier != null && !planTier.isBlank()) ? planTier : "PRO"; }
    public Long getMonthlyTokenLimit() { return monthlyTokenLimit; }
    public void setMonthlyTokenLimit(Long monthlyTokenLimit) { this.monthlyTokenLimit = monthlyTokenLimit; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
