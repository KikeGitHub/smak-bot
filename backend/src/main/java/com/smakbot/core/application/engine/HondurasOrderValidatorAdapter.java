package com.smakbot.core.application.engine;

import com.smakbot.core.domain.model.GeoLocation;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.TenantOrderValidatorPort;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Adaptador de validación para Honduras / SMAK.
 * Delega 1:1 en {@link HondurasOrderValidator} garantizando cero regresiones para SMAK.
 */
@Component
public class HondurasOrderValidatorAdapter implements TenantOrderValidatorPort {

    @Override
    public boolean supports(Tenant tenant) {
        return tenant == null || (tenant.isHonduras() && !tenant.isBakeryScheduled());
    }

    @Override
    public boolean isValidFullName(Tenant tenant, String raw) {
        return HondurasOrderValidator.isValidFullName(raw);
    }

    @Override
    public String extractCleanFullName(Tenant tenant, String raw) {
        return HondurasOrderValidator.extractCleanFullName(raw);
    }

    @Override
    public boolean isValidDeliveryAddress(Tenant tenant, String raw, GeoLocation location) {
        return HondurasOrderValidator.isValidHondurasAddress(raw, location);
    }

    @Override
    public boolean isPartialStreetReference(Tenant tenant, String raw) {
        return HondurasOrderValidator.isPartialStreetReference(raw);
    }

    @Override
    public boolean hasConfiguredLocation(Tenant tenant, String raw) {
        return HondurasOrderValidator.hasHondurasLocation(raw);
    }

    @Override
    public Optional<String> normalizeAndValidatePhone(Tenant tenant, String raw) {
        return HondurasOrderValidator.normalizeAndValidatePhone(raw);
    }

    @Override
    public boolean supportsInvoiceRtn(Tenant tenant) {
        return true;
    }

    @Override
    public boolean requiresScheduledDelivery(Tenant tenant) {
        return false;
    }
}
