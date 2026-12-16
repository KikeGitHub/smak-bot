package com.smakbot.core.application.service;

import com.smakbot.core.infrastructure.persistence.entity.CheckoutPromptEntity;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataCheckoutPromptRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Gestiona las plantillas editables del flujo de compra por tenant (nombre, cantidad, dirección,
 * teléfono con aviso de solo-WhatsApp, modificar y resumen).
 */
@Service
public class CheckoutPromptService {

    public static final String ASK_NAME = "ASK_NAME";
    public static final String ASK_QUANTITY = "ASK_QUANTITY";
    public static final String ASK_ADDRESS = "ASK_ADDRESS";
    public static final String ASK_PHONE = "ASK_PHONE";
    public static final String MODIFY_PROMPT = "MODIFY_PROMPT";
    public static final String CONFIRM_SUMMARY = "CONFIRM_SUMMARY";

    public record PromptSpec(String stepKey, String label, String description, String defaultText, List<String> variables) {}

    public static final List<PromptSpec> CANONICAL_STEPS = List.of(
            new PromptSpec(
                    ASK_NAME,
                    "Pedir nombre completo",
                    "Mensaje que envía el bot cuando el cliente quiere comprar y aún falta su nombre completo.",
                    "Para apartar tu {producto}, ¿cuál es tu nombre completo (nombre y apellido)?",
                    List.of("{producto}", "{precio}")
            ),
            new PromptSpec(
                    ASK_QUANTITY,
                    "Pedir cantidad",
                    "Mensaje que envía el bot cuando ya tiene el nombre pero falta confirmar cuántas unidades desea.",
                    "Gracias, {nombre}. ¿Cuántas unidades de {producto} deseas ordenar? (Ejemplo: 1, 2):",
                    List.of("{nombre}", "{producto}", "{precio}")
            ),
            new PromptSpec(
                    ASK_ADDRESS,
                    "Pedir dirección de entrega",
                    "Mensaje para pedir la dirección de entrega por referencias o agencia Cargo Expreso (sin menciones a GPS).",
                    "Anotado. ¿A dónde te lo enviamos? Escríbenos tu dirección como se la explicarías al repartidor, incluyendo tu ciudad o municipio (o el nombre de la Agencia Cargo Expreso si prefieres recogerlo):",
                    List.of("{nombre}", "{producto}")
            ),
            new PromptSpec(
                    ASK_PHONE,
                    "Pedir número telefónico",
                    "Mensaje para pedir el número de 8 dígitos e indicar que avise si solo recibe llamadas por WhatsApp.",
                    "Dirección registrada. ¿A qué número telefónico de 8 dígitos te contactará Cargo Expreso? Si ese número solo recibe llamadas por WhatsApp, avísanos para dejarlo indicado en tu guía.",
                    List.of("{nombre}", "{direccion}")
            ),
            new PromptSpec(
                    MODIFY_PROMPT,
                    "Preguntar qué dato modificar",
                    "Mensaje cuando el cliente pulsa 'Modificar' en el resumen del pedido.",
                    "Con gusto actualizamos tu pedido. ¿Qué dato deseas cambiar? Puedes indicarme Nombre, Cantidad, Dirección o Teléfono (por ejemplo: \"Cambiar dirección a...\" o \"Quiero 2 unidades\"):",
                    List.of("{nombre}", "{producto}")
            ),
            new PromptSpec(
                    CONFIRM_SUMMARY,
                    "Resumen antes de confirmar",
                    "Resumen del pedido que se muestra antes de los botones Confirmar / Modificar.",
                    "Resumen de tu pedido listo para confirmar:\n- Producto: {producto} ({cantidad})\n- Total: {total} (Envío gratis)\n- Cliente: {nombre} | Tel: {telefono}{nota_whatsapp}\n- Entrega estimada ({ventana}): {direccion}{factura}\n\nEscribe Confirmar para registrar tu pedido (o dime si necesitas factura con RTN).",
                    List.of("{producto}", "{cantidad}", "{total}", "{nombre}", "{telefono}", "{nota_whatsapp}", "{ventana}", "{direccion}", "{factura}")
            )
    );

    private static final Map<String, PromptSpec> SPEC_BY_KEY = new LinkedHashMap<>();
    static {
        for (PromptSpec spec : CANONICAL_STEPS) {
            SPEC_BY_KEY.put(spec.stepKey(), spec);
        }
    }

    private final SpringDataCheckoutPromptRepository promptRepo;

    public CheckoutPromptService(SpringDataCheckoutPromptRepository promptRepo) {
        this.promptRepo = promptRepo;
    }

    public record CheckoutPromptView(
            String stepKey,
            String label,
            String description,
            String promptText,
            String defaultText,
            List<String> variables,
            boolean customized
    ) {}

    public List<CheckoutPromptView> listForTenant(String tenantId) {
        Map<String, CheckoutPromptEntity> overrides = new LinkedHashMap<>();
        if (promptRepo != null && tenantId != null) {
            try {
                for (CheckoutPromptEntity e : promptRepo.findByTenantIdOrderByStepKeyAsc(tenantId)) {
                    overrides.put(e.getStepKey(), e);
                }
            } catch (Exception ignored) {
            }
        }
        List<CheckoutPromptView> views = new ArrayList<>();
        for (PromptSpec spec : CANONICAL_STEPS) {
            CheckoutPromptEntity existing = overrides.get(spec.stepKey());
            String text = (existing != null && existing.getPromptText() != null && !existing.getPromptText().isBlank())
                    ? existing.getPromptText()
                    : spec.defaultText();
            boolean customized = existing != null && !spec.defaultText().equals(text);
            views.add(new CheckoutPromptView(
                    spec.stepKey(), spec.label(), spec.description(), text, spec.defaultText(), spec.variables(), customized
            ));
        }
        return views;
    }

    public String resolveTemplate(String tenantId, String stepKey) {
        PromptSpec spec = SPEC_BY_KEY.get(stepKey);
        String fallback = spec != null ? spec.defaultText() : "";
        if (promptRepo == null || tenantId == null || stepKey == null) {
            return fallback;
        }
        try {
            Optional<CheckoutPromptEntity> entity = promptRepo.findByTenantIdAndStepKey(tenantId, stepKey);
            if (entity.isPresent() && entity.get().getPromptText() != null && !entity.get().getPromptText().isBlank()) {
                return entity.get().getPromptText();
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    public String render(String tenantId, String stepKey, Map<String, String> vars) {
        String template = resolveTemplate(tenantId, stepKey);
        return applyVariables(template, vars);
    }

    public static String applyVariables(String template, Map<String, String> vars) {
        if (template == null) return "";
        String result = template;
        if (vars != null) {
            for (Map.Entry<String, String> entry : vars.entrySet()) {
                result = result.replace("{" + entry.getKey() + "}", entry.getValue() != null ? entry.getValue() : "");
            }
        }
        return result;
    }

    @Transactional
    public CheckoutPromptView savePrompt(String tenantId, String stepKey, String promptText) {
        PromptSpec spec = SPEC_BY_KEY.get(stepKey);
        if (spec == null) {
            throw new IllegalArgumentException("Paso de flujo desconocido: " + stepKey);
        }
        String cleanText = (promptText != null && !promptText.isBlank()) ? promptText.trim() : spec.defaultText();
        CheckoutPromptEntity entity = promptRepo.findByTenantIdAndStepKey(tenantId, stepKey)
                .orElseGet(CheckoutPromptEntity::new);
        entity.setTenantId(tenantId);
        entity.setStepKey(stepKey);
        entity.setLabel(spec.label());
        entity.setPromptText(cleanText);
        promptRepo.save(entity);
        return new CheckoutPromptView(
                spec.stepKey(), spec.label(), spec.description(), cleanText, spec.defaultText(),
                spec.variables(), !spec.defaultText().equals(cleanText)
        );
    }

    @Transactional
    public CheckoutPromptView resetPrompt(String tenantId, String stepKey) {
        PromptSpec spec = SPEC_BY_KEY.get(stepKey);
        if (spec == null) {
            throw new IllegalArgumentException("Paso de flujo desconocido: " + stepKey);
        }
        promptRepo.findByTenantIdAndStepKey(tenantId, stepKey).ifPresent(promptRepo::delete);
        return new CheckoutPromptView(
                spec.stepKey(), spec.label(), spec.description(), spec.defaultText(), spec.defaultText(),
                spec.variables(), false
        );
    }
}
