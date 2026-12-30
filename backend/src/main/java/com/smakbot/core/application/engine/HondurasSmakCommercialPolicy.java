package com.smakbot.core.application.engine;

import com.smakbot.core.domain.model.DeliveryZone;
import com.smakbot.core.domain.model.Order;
import com.smakbot.core.domain.model.OrderStatus;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.TenantCommercialPolicyPort;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Estrategia comercial para Honduras / SMAK (RETAIL_COD).
 * Delega 1:1 en {@link HondurasDeliveryPolicy} garantizando cero regresiones para SMAK.
 */
@Component
public class HondurasSmakCommercialPolicy implements TenantCommercialPolicyPort {

    @Override
    public boolean supports(Tenant tenant) {
        return tenant == null || (tenant.isHonduras() && !tenant.isBakeryScheduled());
    }

    @Override
    public String formatMoney(Tenant tenant, BigDecimal amount) {
        return Money.lempiras(amount);
    }

    @Override
    public Pattern priceMentionPattern(Tenant tenant) {
        return Money.priceMentionPattern(tenant);
    }

    @Override
    public String sanitizeReply(Tenant tenant, String rawReply) {
        return HondurasDeliveryPolicy.sanitizeCustomerReply(rawReply);
    }

    @Override
    public String formatDimensions(Tenant tenant, String rawDimensions) {
        return HondurasDeliveryPolicy.formatDimensionsForHonduras(rawDimensions);
    }

    @Override
    public String formatWeight(Tenant tenant, String rawWeight) {
        return HondurasDeliveryPolicy.formatWeightForHonduras(rawWeight);
    }

    @Override
    public String estimateDeliveryWindow(Tenant tenant, String addressOrZone) {
        return HondurasDeliveryPolicy.estimateDeliveryWindow(addressOrZone);
    }

    @Override
    public int wholesaleThreshold(Tenant tenant, Product product, List<Product> catalog) {
        return HondurasDeliveryPolicy.humanHandoverThreshold(product, catalog);
    }

    @Override
    public boolean enforceHondurasOnlyRules(Tenant tenant) {
        return true;
    }

    @Override
    public OrderStatus initialOrderStatus(Tenant tenant) {
        return OrderStatus.PENDIENTE;
    }

    @Override
    public BigDecimal calculateDeposit(Tenant tenant, BigDecimal total) {
        return BigDecimal.ZERO;
    }

    @Override
    public Optional<DeliveryZone> matchDeliveryZone(Tenant tenant, String address) {
        return Optional.empty();
    }

    @Override
    public String buildPostOrderWhatsAppLink(Tenant tenant, Order order) {
        return null;
    }
}
