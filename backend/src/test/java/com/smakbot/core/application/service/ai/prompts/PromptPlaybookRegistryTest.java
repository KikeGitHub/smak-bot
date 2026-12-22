package com.smakbot.core.application.service.ai.prompts;

import com.smakbot.core.domain.model.Channel;
import com.smakbot.core.domain.model.ChatSession;
import com.smakbot.core.domain.model.CheckoutStep;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PromptPlaybookRegistryTest {

    private final PromptPlaybookRegistry registry = new PromptPlaybookRegistry();

    @Test
    @DisplayName("Carga correctamente core/persona_y_seguridad.md y los 7 módulos .md desde classpath")
    void testLoadsCoreAndAllSevenModules() {
        assertFalse(registry.getCorePrompt().isBlank(), "Core prompt debe cargarse desde classpath");
        assertEquals(7, registry.availableModules().size());

        assertTrue(registry.getModule("cotizacion").isPresent());
        assertTrue(registry.getModule("venta").isPresent());
        assertTrue(registry.getModule("pago").isPresent());
        assertTrue(registry.getModule("tracking").isPresent());
        assertTrue(registry.getModule("envios").isPresent());
        assertTrue(registry.getModule("media").isPresent());
        assertTrue(registry.getModule("garantias_soporte").isPresent());

        // Aliases
        assertTrue(registry.getModule("cotizaciones").isPresent());
        assertTrue(registry.getModule("precio").isPresent());
        assertTrue(registry.getModule("descuento").isPresent());
        assertTrue(registry.getModule("pagos").isPresent());
        assertTrue(registry.getModule("rastreo").isPresent());
        assertTrue(registry.getModule("fotos").isPresent());
        assertTrue(registry.getModule("garantia").isPresent());
    }

    @Test
    @DisplayName("Enrutador selecciona únicamente los módulos relevantes y respeta el tope de 2 módulos por turno")
    void testSelectiveRoutingAndMaxModulesCap() {
        ChatSession idle = new ChatSession("smak:WEB:pb-1", "smak", Channel.WEB);

        assertEquals(List.of(), registry.selectModuleNamesForTurn(idle, "hola"));
        assertEquals(List.of(PromptPlaybookRegistry.MODULE_COTIZACION),
                registry.selectModuleNamesForTurn(idle, "cuanto es lo menos"));
        assertEquals(List.of(PromptPlaybookRegistry.MODULE_COTIZACION, PromptPlaybookRegistry.MODULE_VENTA),
                registry.selectModuleNamesForTurn(idle, "cuanto cuesta la silla gamer"));
        assertEquals(List.of(PromptPlaybookRegistry.MODULE_TRACKING),
                registry.selectModuleNamesForTurn(idle, "donde va mi pedido smak-ord-1001"));
        assertEquals(List.of(PromptPlaybookRegistry.MODULE_PAGO),
                registry.selectModuleNamesForTurn(idle, "aceptan transferencia banpais o factura rtn"));
        assertEquals(List.of(PromptPlaybookRegistry.MODULE_ENVIOS),
                registry.selectModuleNamesForTurn(idle, "entregas con forza a roatan"));
        assertEquals(List.of(PromptPlaybookRegistry.MODULE_MEDIA),
                registry.selectModuleNamesForTurn(idle, "tienes fotos reales o video"));
        assertEquals(List.of(PromptPlaybookRegistry.MODULE_GARANTIAS),
                registry.selectModuleNamesForTurn(idle, "llego una pieza rota necesito garantia y manual de armado"));

        // Múltiples temas simultáneos -> nunca excede 2 módulos por turno
        List<String> multi = registry.selectModuleNamesForTurn(
                idle, "garantia rastreo guia fotos reales pago banpais envio forza cuanto cuesta");
        assertEquals(PromptPlaybookRegistry.MAX_MODULES_PER_TURN, multi.size());

        // En checkout activo agrega venta junto al módulo consultado
        idle.setStep(CheckoutStep.NAME);
        List<String> midCheckout = registry.selectModuleNamesForTurn(idle, "entregas con forza");
        assertTrue(midCheckout.contains(PromptPlaybookRegistry.MODULE_ENVIOS));
        assertTrue(midCheckout.contains(PromptPlaybookRegistry.MODULE_VENTA));
    }
}
