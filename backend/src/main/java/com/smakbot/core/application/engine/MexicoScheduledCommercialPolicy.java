package com.smakbot.core.application.engine;

import com.smakbot.core.domain.model.DeliveryZone;
import com.smakbot.core.domain.model.Order;
import com.smakbot.core.domain.model.OrderStatus;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.TenantCommercialPolicyPort;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Estrategia comercial para México / pedidos programados (ej. Pastelería CDMX en MXN).
 * No aplica reglas exclusivas de Honduras (ni pulgadas/libras, ni "1 a 3 días hábiles", ni mayoreo SMAK).
 */
@Component
public class MexicoScheduledCommercialPolicy implements TenantCommercialPolicyPort {

    private static final Pattern SURROGATE_OR_SYMBOL_EMOJI = Pattern.compile(
            "[\\uD800-\\uDBFF][\\uDC00-\\uDFFF]|[\\u2600-\\u27BF\\u23E9-\\u23FA\\u25AA-\\u25FE\\u2B05-\\u2B55\\uFE00-\\uFE0F\\u200D]"
    );
    private static final Pattern POSTAL_CODE_5 = Pattern.compile("\\b(\\d{5})\\b");

    @Override
    public boolean supports(Tenant tenant) {
        return tenant != null && (tenant.isMexico() || tenant.isBakeryScheduled());
    }

    @Override
    public String formatMoney(Tenant tenant, BigDecimal amount) {
        return Money.format(amount, tenant);
    }

    @Override
    public Pattern priceMentionPattern(Tenant tenant) {
        return Money.priceMentionPattern(tenant);
    }

    @Override
    public String sanitizeReply(Tenant tenant, String rawReply) {
        if (rawReply == null || rawReply.isBlank()) {
            return "";
        }
        String text = rawReply.replace("\r\n", "\n");
        text = text.replace("\\n", "\n");
        text = text.replaceAll("\\*\\*([^*]+)\\*\\*", "$1");
        text = text.replaceAll("\\*([^*\\n]+)\\*", "$1");
        text = text.replace("*", "");
        text = SURROGATE_OR_SYMBOL_EMOJI.matcher(text).replaceAll("");
        text = text.replaceAll("[ \\t]{2,}", " ");
        text = text.replaceAll(" +([.,!?:;])", "$1");
        text = text.replaceAll("(?m)^[ \\t]+|[ \\t]+$", "");
        text = text.replaceAll("\\n{3,}", "\n\n");
        return text.trim();
    }

    @Override
    public String formatDimensions(Tenant tenant, String rawDimensions) {
        return (rawDimensions != null && !rawDimensions.isBlank()) ? rawDimensions.trim() : "Estándar";
    }

    @Override
    public String formatWeight(Tenant tenant, String rawWeight) {
        return (rawWeight != null && !rawWeight.isBlank()) ? rawWeight.trim() : "N/A";
    }

    @Override
    public String estimateDeliveryWindow(Tenant tenant, String addressOrZone) {
        int lead = tenant != null ? Math.max(1, tenant.minLeadDays()) : 1;
        return "entrega programada (mínimo " + lead + (lead == 1 ? " día" : " días") + " de anticipación)";
    }

    @Override
    public int wholesaleThreshold(Tenant tenant, Product product, List<Product> catalog) {
        // Pastelería / pedidos programados no escalan a mayoreo SMAK a las 2 o 5 unidades
        return 50;
    }

    @Override
    public boolean enforceHondurasOnlyRules(Tenant tenant) {
        return false;
    }

    @Override
    public OrderStatus initialOrderStatus(Tenant tenant) {
        if (tenant != null && tenant.depositPercent() > 0) {
            return OrderStatus.PENDIENTE_ANTICIPO;
        }
        return OrderStatus.SOLICITUD_RECIBIDA;
    }

    @Override
    public BigDecimal calculateDeposit(Tenant tenant, BigDecimal total) {
        if (tenant == null || tenant.depositPercent() <= 0 || total == null || total.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return total.multiply(BigDecimal.valueOf(tenant.depositPercent()))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    @Override
    public Optional<DeliveryZone> matchDeliveryZone(Tenant tenant, String address) {
        if (tenant == null || tenant.deliveryZones() == null || tenant.deliveryZones().isEmpty()
                || address == null || address.isBlank()) {
            return Optional.empty();
        }
        String normAddr = HondurasDeliveryPolicy.normalize(address);

        // 1. Coincidencia por prefijo de Código Postal (ej. 06700 -> prefijo 067)
        Matcher cpMatcher = POSTAL_CODE_5.matcher(address);
        if (cpMatcher.find()) {
            String cp = cpMatcher.group(1);
            for (DeliveryZone z : tenant.deliveryZones()) {
                for (String prefix : z.postalPrefixes()) {
                    if (prefix != null && !prefix.isBlank() && cp.startsWith(prefix.trim())) {
                        return Optional.of(z);
                    }
                }
            }
        }

        // 2. Coincidencia por colonia / alcaldía / sucursal configurada
        String padded = " " + normAddr + " ";
        for (DeliveryZone z : tenant.deliveryZones()) {
            for (String kw : z.keywords()) {
                String normKw = HondurasDeliveryPolicy.normalize(kw);
                if (!normKw.isBlank() && padded.contains(" " + normKw + " ")) {
                    return Optional.of(z);
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public String buildPostOrderWhatsAppLink(Tenant tenant, Order order) {
        if (tenant == null || order == null) return null;
        String digits = tenant.phoneDigits();
        if (digits.isBlank()) return null;
        StringBuilder msg = new StringBuilder();
        msg.append("Hola ").append(tenant.name()).append(", acabo de registrar mi pedido ")
                .append(order.orderNumber()).append(": ")
                .append(order.quantity()).append("x ").append(order.productName())
                .append(" | Total: ").append(formatMoney(tenant, order.total()));
        if (order.depositAmount() != null && order.depositAmount().signum() > 0) {
            msg.append(" | Anticipo (").append(tenant.depositPercent()).append("%): ")
                    .append(formatMoney(tenant, order.depositAmount()));
        }
        if (order.scheduledDeliveryDate() != null) {
            msg.append(" | Entrega: ").append(order.scheduledDeliveryDate());
            if (order.scheduledDeliverySlot() != null && !order.scheduledDeliverySlot().isBlank()) {
                msg.append(" ").append(order.scheduledDeliverySlot());
            }
        }
        msg.append(". Quiero confirmar el pago de mi anticipo.");
        String encoded = URLEncoder.encode(msg.toString(), StandardCharsets.UTF_8).replace("+", "%20");
        return "https://wa.me/" + digits + "?text=" + encoded;
    }
}
