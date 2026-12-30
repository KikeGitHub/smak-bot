package com.smakbot.core.application.engine;

import com.smakbot.core.domain.model.DeliveryZone;
import com.smakbot.core.domain.model.GeoLocation;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.TenantOrderValidatorPort;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validador de pedidos para México (ej. Pastelería CDMX):
 * valida zonas configuradas en {@code tenant.deliveryZones}, códigos postales de 5 dígitos
 * o recolección en sucursal, y teléfonos de 10 dígitos MX (o 7-15 dígitos internacionales).
 */
@Component
public class MexicoOrderValidatorAdapter implements TenantOrderValidatorPort {

    private static final Pattern POSTAL_CODE_5 = Pattern.compile("\\b\\d{5}\\b");
    private static final Pattern URL_PATTERN = Pattern.compile("https?://\\S+|www\\.\\S+", Pattern.CASE_INSENSITIVE);
    private static final Pattern PHONE_CONTIGUOUS = Pattern.compile("(?<![\\d.])(\\+?\\(?\\d(?:[\\s\\-()]?\\d){6,14})(?![\\d.])");
    private static final Pattern REPEATED_DIGITS = Pattern.compile("^(\\d)\\1+$");

    private final MexicoScheduledCommercialPolicy mxPolicy;

    public MexicoOrderValidatorAdapter(MexicoScheduledCommercialPolicy mxPolicy) {
        this.mxPolicy = mxPolicy;
    }

    @Override
    public boolean supports(Tenant tenant) {
        return tenant != null && (tenant.isMexico() || tenant.isBakeryScheduled());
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
        if (location != null && location.lat() != null && location.lng() != null) {
            return true;
        }
        if (raw == null || raw.isBlank()) return false;
        String trimmed = raw.trim();
        if (trimmed.contains("?") || trimmed.contains("¿")) return false;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.contains("maps.google") || lower.contains("maps.app.goo.gl") || lower.contains("goo.gl/maps")) {
            return true;
        }
        String norm = HondurasDeliveryPolicy.normalize(trimmed);
        if (norm.contains("sucursal") || norm.contains("recoger") || norm.contains("recoleccion") || norm.contains("pickup")) {
            return true;
        }
        String[] words = trimmed.split("\\s+");
        if (trimmed.length() < 8 || words.length < 2) {
            return false;
        }
        boolean hasPostal = POSTAL_CODE_5.matcher(trimmed).find();
        boolean hasZone = mxPolicy.matchDeliveryZone(tenant, trimmed).isPresent();
        boolean mentionsCdmx = norm.contains("cdmx") || norm.contains("ciudad de mexico") || norm.contains("mexico");
        return hasPostal || hasZone || mentionsCdmx;
    }

    @Override
    public boolean isPartialStreetReference(Tenant tenant, String raw) {
        if (raw == null || raw.isBlank()) return false;
        String trimmed = raw.trim();
        if (trimmed.contains("?") || trimmed.contains("¿")) return false;
        if (hasConfiguredLocation(tenant, trimmed)) return false;
        return trimmed.length() >= 6 && trimmed.split("\\s+").length >= 2;
    }

    @Override
    public boolean hasConfiguredLocation(Tenant tenant, String raw) {
        if (raw == null || raw.isBlank()) return false;
        if (POSTAL_CODE_5.matcher(raw).find()) return true;
        Optional<DeliveryZone> matched = mxPolicy.matchDeliveryZone(tenant, raw);
        if (matched.isPresent()) return true;
        String norm = HondurasDeliveryPolicy.normalize(raw);
        return norm.contains("cdmx") || norm.contains("ciudad de mexico");
    }

    @Override
    public Optional<String> normalizeAndValidatePhone(Tenant tenant, String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String cleaned = URL_PATTERN.matcher(raw).replaceAll(" ");
        Matcher m = PHONE_CONTIGUOUS.matcher(cleaned);
        if (!m.find()) return Optional.empty();
        String matched = m.group(1).trim();
        boolean hasPlus = matched.startsWith("+");
        String digits = matched.replaceAll("\\D", "");
        if (digits.length() < 7 || digits.length() > 15) return Optional.empty();
        if (REPEATED_DIGITS.matcher(digits).matches() || "1234567890".equals(digits) || "12345678".equals(digits)) {
            return Optional.empty();
        }
        if (digits.length() == 12 && digits.startsWith("52")) {
            String local10 = digits.substring(2);
            return Optional.of(local10.substring(0, 2) + "-" + local10.substring(2, 6) + "-" + local10.substring(6));
        }
        if (digits.length() == 10 && !hasPlus) {
            return Optional.of(digits.substring(0, 2) + "-" + digits.substring(2, 6) + "-" + digits.substring(6));
        }
        return Optional.of(hasPlus ? "+" + digits : digits);
    }

    @Override
    public boolean supportsInvoiceRtn(Tenant tenant) {
        return false;
    }

    @Override
    public boolean requiresScheduledDelivery(Tenant tenant) {
        return tenant != null && tenant.isBakeryScheduled();
    }
}
