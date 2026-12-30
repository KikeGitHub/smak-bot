package com.smakbot.core.domain.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.util.List;

/** Zona de cobertura configurable por tenant (ej. colonias/CP en CDMX con su tarifa de envío). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DeliveryZone(
        String zone,
        List<String> postalPrefixes,
        List<String> keywords,
        BigDecimal shippingCost
) {
    public DeliveryZone {
        postalPrefixes = postalPrefixes == null ? List.of() : List.copyOf(postalPrefixes);
        keywords = keywords == null ? List.of() : List.copyOf(keywords);
        shippingCost = shippingCost == null ? BigDecimal.ZERO : shippingCost;
    }
}
