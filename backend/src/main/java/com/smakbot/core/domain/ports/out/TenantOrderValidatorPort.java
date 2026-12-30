package com.smakbot.core.domain.ports.out;

import com.smakbot.core.domain.model.GeoLocation;
import com.smakbot.core.domain.model.Tenant;

import java.util.Optional;

/**
 * Puerto de salida para validaciones deterministas de datos de pedido por país/vertical.
 */
public interface TenantOrderValidatorPort {

    boolean supports(Tenant tenant);

    boolean isValidFullName(Tenant tenant, String raw);

    String extractCleanFullName(Tenant tenant, String raw);

    boolean isValidDeliveryAddress(Tenant tenant, String raw, GeoLocation location);

    boolean isPartialStreetReference(Tenant tenant, String raw);

    boolean hasConfiguredLocation(Tenant tenant, String raw);

    Optional<String> normalizeAndValidatePhone(Tenant tenant, String raw);

    boolean supportsInvoiceRtn(Tenant tenant);

    boolean requiresScheduledDelivery(Tenant tenant);
}
