package com.smakbot.core.domain.model;

import java.util.List;
import java.util.Locale;

/** Comercio / negocio registrado en la plataforma (multitenant) con vertical, moneda y zonas parametrizables. */
public record Tenant(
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
        String vertical,
        List<DeliveryZone> deliveryZones,
        int depositPercent,
        Integer maxDailyOrders,
        int minLeadDays,
        String defaultCarrier,
        String privacyPolicyUrl,
        String planTier,
        Long monthlyTokenLimit
) {
    public Tenant {
        vertical = (vertical != null && !vertical.isBlank()) ? vertical.trim().toUpperCase(Locale.ROOT) : "RETAIL_COD";
        deliveryZones = deliveryZones == null ? List.of() : List.copyOf(deliveryZones);
        depositPercent = Math.max(0, Math.min(100, depositPercent));
        minLeadDays = Math.max(0, minLeadDays);
        defaultCarrier = (defaultCarrier != null && !defaultCarrier.isBlank()) ? defaultCarrier.trim() : "Cargo Expreso";
        planTier = (planTier != null && !planTier.isBlank()) ? planTier.trim().toUpperCase(Locale.ROOT) : "PRO";
    }

    /** Constructor retrocompatible de 10 argumentos (comportamiento SMAK/HN por defecto). */
    public Tenant(
            String id, String name, String country, String currency, String phoneContact,
            boolean active, String businessType, String botPersona, String scopePolicy, String orderPrefix
    ) {
        this(id, name, country, currency, phoneContact, active, businessType, botPersona, scopePolicy, orderPrefix,
                "RETAIL_COD", List.of(), 0, null, 0, "Cargo Expreso", null, "PRO", null);
    }

    /** Constructor retrocompatible de 6 argumentos. */
    public Tenant(String id, String name, String country, String currency, String phoneContact, boolean active) {
        this(id, name, country, currency, phoneContact, active, null, null, null, null);
    }

    /** Número de contacto solo con dígitos, útil para enlaces wa.me. */
    public String phoneDigits() {
        return phoneContact == null ? "" : phoneContact.replaceAll("\\D", "");
    }

    public String effectiveOrderPrefix() {
        if (orderPrefix != null && !orderPrefix.isBlank()) {
            return orderPrefix;
        }
        return (id != null && id.toLowerCase().contains("calzado")) ? "CALZ-ORD" : "SMAK-ORD";
    }

    public String effectiveCurrencyCode() {
        if (currency != null && !currency.isBlank()) {
            String c = currency.trim().toUpperCase(Locale.ROOT);
            if ("L.".equals(c) || "L".equals(c) || "LPS".equals(c)) return "HNL";
            return c;
        }
        if (isMexico()) return "MXN";
        return "HNL";
    }

    public boolean isMexico() {
        if (country == null) return false;
        String c = country.trim().toUpperCase(Locale.ROOT);
        return c.equals("MX") || c.contains("MEX");
    }

    public boolean isHonduras() {
        if (country == null || country.isBlank()) return true;
        String c = country.trim().toUpperCase(Locale.ROOT);
        return c.equals("HN") || c.contains("HONDURAS");
    }

    public boolean isBakeryScheduled() {
        return "BAKERY_SCHEDULED".equalsIgnoreCase(vertical);
    }
}
