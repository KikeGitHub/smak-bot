package com.smakbot.core.domain.ports.out;

import com.smakbot.core.domain.model.DeliveryZone;
import com.smakbot.core.domain.model.Order;
import com.smakbot.core.domain.model.OrderStatus;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.Tenant;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Puerto de salida para políticas comerciales, monetarias, logísticas y de tono por tenant/vertical.
 */
public interface TenantCommercialPolicyPort {

    boolean supports(Tenant tenant);

    String formatMoney(Tenant tenant, BigDecimal amount);

    Pattern priceMentionPattern(Tenant tenant);

    String sanitizeReply(Tenant tenant, String rawReply);

    String formatDimensions(Tenant tenant, String rawDimensions);

    String formatWeight(Tenant tenant, String rawWeight);

    String estimateDeliveryWindow(Tenant tenant, String addressOrZone);

    int wholesaleThreshold(Tenant tenant, Product product, List<Product> catalog);

    boolean enforceHondurasOnlyRules(Tenant tenant);

    OrderStatus initialOrderStatus(Tenant tenant);

    BigDecimal calculateDeposit(Tenant tenant, BigDecimal total);

    Optional<DeliveryZone> matchDeliveryZone(Tenant tenant, String address);

    String buildPostOrderWhatsAppLink(Tenant tenant, Order order);
}
