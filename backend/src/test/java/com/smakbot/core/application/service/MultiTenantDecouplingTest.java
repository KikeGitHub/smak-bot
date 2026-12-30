package com.smakbot.core.application.service;

import com.smakbot.core.application.engine.Money;
import com.smakbot.core.application.engine.TenantStrategyResolver;
import com.smakbot.core.application.service.ai.prompts.PromptPlaybookRegistry;
import com.smakbot.core.domain.model.DeliveryZone;
import com.smakbot.core.domain.model.Order;
import com.smakbot.core.domain.model.OrderStatus;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.TenantCommercialPolicyPort;
import com.smakbot.core.domain.ports.out.TenantOrderValidatorPort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MultiTenantDecouplingTest {

    private final TenantStrategyResolver resolver = TenantStrategyResolver.defaultResolver();

    private Tenant smakTenant() {
        return new Tenant("smak", "SMAK Muebles", "HN", "HNL", "+504 3306-2631", true);
    }

    private Tenant bakeryMxTenant() {
        return new Tenant(
                "pasteleria-cdmx",
                "Dulce Atelier CDMX",
                "MX",
                "MXN",
                "+52 55 1234 5678",
                true,
                "Pastelería artesanal CDMX",
                null,
                null,
                "PAST-ORD",
                "BAKERY_SCHEDULED",
                List.of(
                        new DeliveryZone("Roma / Condesa", List.of("067", "061"), List.of("roma", "condesa"), new BigDecimal("90")),
                        new DeliveryZone("Polanco", List.of("115"), List.of("polanco"), new BigDecimal("110")),
                        new DeliveryZone("Sucursal Roma Norte", List.of(), List.of("sucursal", "recoger"), BigDecimal.ZERO)
                ),
                50,
                12,
                1,
                "Reparto propio CDMX",
                "/privacidad",
                "STARTER",
                2_000_000L
        );
    }

    @Test
    @DisplayName("SMAK Honduras conserva exactamente su estrategia HN/HNL (L., pulgadas/libras, 1 a 3 días, RTN)")
    void testSmakHondurasRemainsUntouched() {
        Tenant smak = smakTenant();
        TenantCommercialPolicyPort policy = resolver.policyFor(smak);
        TenantOrderValidatorPort validator = resolver.validatorFor(smak);

        assertTrue(policy.enforceHondurasOnlyRules(smak));
        assertEquals("L.1,899", policy.formatMoney(smak, new BigDecimal("1899")));
        assertEquals("entre 1 y 3 días hábiles", policy.estimateDeliveryWindow(smak, "San Pedro Sula"));
        assertTrue(policy.formatDimensions(smak, "180 x 120 x 30 cm").contains("pulgadas"));
        assertTrue(policy.formatWeight(smak, "80 kg").contains("libras"));
        assertEquals(OrderStatus.PENDIENTE, policy.initialOrderStatus(smak));
        assertTrue(validator.supportsInvoiceRtn(smak));
        assertFalse(validator.requiresScheduledDelivery(smak));
        assertTrue(validator.isValidDeliveryAddress(smak, "Col. Miramontes casa 15, Tegucigalpa", null));
        assertFalse(validator.isValidDeliveryAddress(smak, "Calle Orizaba 100, Roma Norte 06700", null));
    }

    @Test
    @DisplayName("Pastelería CDMX usa MXN, zonas CDMX, anticipo 50%, sin reglas de Honduras ni conversión a pulgadas/libras")
    void testBakeryMexicoPolicyAndValidator() {
        Tenant bakery = bakeryMxTenant();
        TenantCommercialPolicyPort policy = resolver.policyFor(bakery);
        TenantOrderValidatorPort validator = resolver.validatorFor(bakery);

        assertFalse(policy.enforceHondurasOnlyRules(bakery));
        assertEquals("$720 MXN", policy.formatMoney(bakery, new BigDecimal("720")));
        assertEquals("$720 MXN", Money.format(new BigDecimal("720"), bakery));
        // No convierte cm/porciones a pulgadas ni kg a libras
        assertEquals("22 cm diámetro (12 porciones)", policy.formatDimensions(bakery, "22 cm diámetro (12 porciones)"));
        assertEquals("1.8 kg aprox.", policy.formatWeight(bakery, "1.8 kg aprox."));
        // No sobreescribe fechas programadas por "1 a 3 días hábiles"
        assertEquals("Tu pastel queda programado para el 15 de mayo en 1 a 2 días.",
                policy.sanitizeReply(bakery, "**Tu pastel** queda programado para el 15 de mayo en 1 a 2 días."));

        // Validación de dirección CDMX por CP y colonia + costo de envío + anticipo 50%
        assertTrue(validator.isValidDeliveryAddress(bakery, "Calle Orizaba 100, Col. Roma Norte, CP 06700", null));
        DeliveryZone roma = policy.matchDeliveryZone(bakery, "Calle Orizaba 100, CP 06700").orElseThrow();
        assertEquals(new BigDecimal("90"), roma.shippingCost());
        assertEquals(new BigDecimal("405.00"), policy.calculateDeposit(bakery, new BigDecimal("810")));
        assertEquals(OrderStatus.PENDIENTE_ANTICIPO, policy.initialOrderStatus(bakery));
        assertFalse(validator.supportsInvoiceRtn(bakery));
        assertTrue(validator.requiresScheduledDelivery(bakery));

        // Teléfono MX 10 dígitos
        assertEquals("55-1234-5678", validator.normalizeAndValidatePhone(bakery, "5512345678").orElseThrow());

        // Enlace wa.me post-orden con anticipo
        Order sampleOrder = new Order(
                UUID.randomUUID(), bakery.id(), "PAST-ORD-1001", "Sofía Ramírez", "55-1234-5678",
                "Calle Orizaba 100, Roma Norte 06700", null, null, null,
                "PAST-001", "Pastel Tres Leches Frutos Rojos", 1, new BigDecimal("720"), new BigDecimal("810"),
                OrderStatus.PENDIENTE_ANTICIPO, false, null, null, null, "Reparto propio CDMX", null,
                "WEB", "sf-1", null, null, null, null, List.of(), false, null,
                LocalDate.of(2026, 5, 15), "14:00-16:00", new BigDecimal("90"), new BigDecimal("405.00"),
                "Feliz Cumpleaños Ana", null, Map.of("flavor", "Vainilla")
        );
        String waLink = policy.buildPostOrderWhatsAppLink(bakery, sampleOrder);
        assertNotNull(waLink);
        assertTrue(waLink.startsWith("https://wa.me/525512345678?text="));
        assertTrue(waLink.contains("PAST-ORD-1001"));
    }

    @Test
    @DisplayName("PromptPlaybookRegistry carga playbooks bakery_mx para pastelería sin afectar SMAK Honduras")
    void testPlaybookRegistryPerVertical() {
        PromptPlaybookRegistry registry = new PromptPlaybookRegistry();
        String smakCore = registry.getCorePromptForTenant(smakTenant());
        String bakeryCore = registry.getCorePromptForTenant(bakeryMxTenant());

        assertTrue(smakCore.contains("SMAK Honduras"));
        assertTrue(bakeryCore.contains("pesos mexicanos") && bakeryCore.contains("MXN"));
        assertFalse(bakeryCore.contains("Cargo Expreso"));
    }
}
