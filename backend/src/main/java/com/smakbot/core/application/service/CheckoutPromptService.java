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
 * Gestiona las 17 plantillas editables del flujo completo de ventas y confirmación de compra por tenant.
 * Sirve como fuente única de verdad tanto para el motor determinista (SalesEngineService) como para
 * el contexto oficial del asistente IA (OpenAiSalesAssistantAdapter).
 */
@Service
public class CheckoutPromptService {

    // Grupo 1: Inicio y Cotización
    public static final String GREETING = "GREETING";
    public static final String START_PURCHASE = "START_PURCHASE";
    public static final String MULTI_UNIT_QUOTE = "MULTI_UNIT_QUOTE";

    // Grupo 2: Captura de Datos del Cliente
    public static final String ASK_NAME = "ASK_NAME";
    public static final String INVALID_NAME = "INVALID_NAME";
    public static final String ASK_QUANTITY = "ASK_QUANTITY";
    public static final String ASK_ADDRESS = "ASK_ADDRESS";
    public static final String ASK_PHONE = "ASK_PHONE";
    public static final String INVALID_PHONE = "INVALID_PHONE";

    // Grupo 3: Facturación RTN
    public static final String ASK_RTN = "ASK_RTN";
    public static final String ASK_BUSINESS_NAME = "ASK_BUSINESS_NAME";

    // Grupo 4: Resumen, Modificación y Confirmación
    public static final String CONFIRM_SUMMARY = "CONFIRM_SUMMARY";
    public static final String MODIFY_PROMPT = "MODIFY_PROMPT";
    public static final String FINAL_CONFIRMATION = "FINAL_CONFIRMATION";

    // Grupo 5: Casos Especiales y Despacho
    public static final String WHOLESALE_HANDOVER = "WHOLESALE_HANDOVER";
    public static final String ASK_CANCEL_REASON = "ASK_CANCEL_REASON";
    public static final String DISPATCH_NOTIFICATION = "DISPATCH_NOTIFICATION";

    public record PromptSpec(
            String stepKey,
            String group,
            String label,
            String description,
            String defaultText,
            List<String> variables
    ) {}

    public static final List<PromptSpec> CANONICAL_STEPS = List.of(
            // --- Grupo 1: Inicio y Cotización ---
            new PromptSpec(
                    GREETING,
                    "Inicio y Cotización",
                    "Saludo inicial del bot",
                    "Respuesta breve cuando el cliente únicamente saluda (ej. 'Hola', 'Buenas tardes').",
                    "Hola, ¿en qué puedo ayudarte?",
                    List.of("{negocio}")
            ),
            new PromptSpec(
                    START_PURCHASE,
                    "Inicio y Cotización",
                    "Confirmación al iniciar compra",
                    "Primera confirmación de disponibilidad, precio fijo y envío gratis antes de pedir el nombre.",
                    "Con gusto, tenemos disponible {producto} a {precio} (precio fijo con envío gratis en Honduras y pago contra entrega).",
                    List.of("{producto}", "{precio}")
            ),
            new PromptSpec(
                    MULTI_UNIT_QUOTE,
                    "Inicio y Cotización",
                    "Confirmación de cantidad y total",
                    "Respuesta homologada cuando el cliente indica cantidad (ej. 'quiero 2', 'quiero 3 piezas').",
                    "Perfecto, anotamos {cantidad} de {producto} (total {total} con envío gratis y pago contra entrega).",
                    List.of("{cantidad}", "{producto}", "{total}", "{precio}")
            ),

            // --- Grupo 2: Captura de Datos del Cliente ---
            new PromptSpec(
                    ASK_NAME,
                    "Captura de Datos",
                    "Pedir nombre completo",
                    "Mensaje que envía el bot cuando el cliente quiere comprar y aún falta su nombre completo.",
                    "Para apartar tu {producto}, ¿cuál es tu nombre completo (nombre y apellido)?",
                    List.of("{producto}", "{precio}")
            ),
            new PromptSpec(
                    INVALID_NAME,
                    "Captura de Datos",
                    "Nombre incompleto (sin apellido)",
                    "Mensaje de corrección cuando el cliente escribe solo un nombre o un texto que no es nombre propio.",
                    "Para registrar tu pedido necesito tu nombre completo (nombre y al menos un apellido, por ejemplo: Carlos Mendoza):",
                    List.of("{producto}")
            ),
            new PromptSpec(
                    ASK_QUANTITY,
                    "Captura de Datos",
                    "Pedir cantidad",
                    "Mensaje cuando ya tenemos el nombre pero falta confirmar cuántas unidades desea.",
                    "Gracias, {nombre}. ¿Cuántas unidades de {producto} deseas ordenar? (Ejemplo: 1, 2):",
                    List.of("{nombre}", "{producto}", "{precio}")
            ),
            new PromptSpec(
                    ASK_ADDRESS,
                    "Captura de Datos",
                    "Pedir dirección de entrega",
                    "Mensaje para pedir dirección por referencias o Agencia Cargo Expreso (sin menciones a GPS).",
                    "Anotado. ¿A dónde te lo enviamos? Escríbenos tu dirección como se la explicarías al repartidor, incluyendo tu ciudad o municipio (o el nombre de la Agencia Cargo Expreso si prefieres recogerlo):",
                    List.of("{nombre}", "{producto}")
            ),
            new PromptSpec(
                    ASK_PHONE,
                    "Captura de Datos",
                    "Pedir número telefónico",
                    "Mensaje para pedir el número telefónico e indicar que avise si solo recibe llamadas por WhatsApp.",
                    "Dirección registrada. ¿A qué número telefónico te contactará Cargo Expreso? Si ese número solo recibe llamadas por WhatsApp, avísanos para dejarlo indicado en tu guía.",
                    List.of("{nombre}", "{direccion}")
            ),
            new PromptSpec(
                    INVALID_PHONE,
                    "Captura de Datos",
                    "Teléfono inválido",
                    "Mensaje cuando el número ingresado no es un teléfono válido.",
                    "Por favor indícanos un número telefónico válido para que Cargo Expreso pueda contactarte. Si solo recibe llamadas por WhatsApp, avísanos para indicarlo en la guía:",
                    List.of("{nombre}")
            ),

            // --- Grupo 3: Facturación RTN ---
            new PromptSpec(
                    ASK_RTN,
                    "Facturación RTN",
                    "Pedir RTN (14 dígitos)",
                    "Mensaje cuando el cliente solicita factura con RTN por iniciativa propia.",
                    "Por favor indícanos tu número de RTN de Honduras (14 dígitos numéricos, ejemplo: 08011990123456):",
                    List.of("{nombre}")
            ),
            new PromptSpec(
                    ASK_BUSINESS_NAME,
                    "Facturación RTN",
                    "Pedir Razón Social para factura",
                    "Mensaje después de validar el RTN de 14 dígitos.",
                    "RTN registrado ({rtn}). ¿Cuál es el Nombre o Razón Social de la empresa para la factura?",
                    List.of("{rtn}", "{nombre}")
            ),

            // --- Grupo 4: Resumen, Modificación y Confirmación ---
            new PromptSpec(
                    CONFIRM_SUMMARY,
                    "Resumen y Confirmación",
                    "Resumen antes de confirmar",
                    "Resumen del pedido mostrado antes de los botones Confirmar / Modificar.",
                    "Resumen de tu pedido listo para confirmar:\n- Producto: {producto} ({cantidad})\n- Total: {total} (Envío gratis)\n- Cliente: {nombre} | Tel: {telefono}{nota_whatsapp}\n- Entrega estimada ({ventana}): {direccion}{factura}\n\nEscribe Confirmar para registrar tu pedido.",
                    List.of("{producto}", "{cantidad}", "{total}", "{nombre}", "{telefono}", "{nota_whatsapp}", "{ventana}", "{direccion}", "{factura}")
            ),
            new PromptSpec(
                    MODIFY_PROMPT,
                    "Resumen y Confirmación",
                    "Preguntar qué dato modificar",
                    "Mensaje cuando el cliente pulsa 'Modificar' en el resumen del pedido.",
                    "Con gusto actualizamos tu pedido. ¿Qué dato deseas cambiar? Puedes indicarme Nombre, Cantidad, Dirección o Teléfono (por ejemplo: \"Cambiar dirección a...\" o \"Quiero 2 unidades\"):",
                    List.of("{nombre}", "{producto}")
            ),
            new PromptSpec(
                    FINAL_CONFIRMATION,
                    "Resumen y Confirmación",
                    "Confirmación final de pedido registrado",
                    "Mensaje final enviado al cliente una vez que confirma y la orden se guarda en BD.",
                    "Muchas gracias, {nombre}. Tu pedido {orden} ha quedado registrado.\n\n- Producto: {cantidad} de {producto}\n- Total a pagar contra entrega: {total} (Envío gratis)\n- Dirección: {direccion}\n- Teléfono: {telefono}{nota_whatsapp}\n- Entrega estimada: {ventana}\n\nAviso importante para tu entrega:\n- El tiempo de {ventana} es aproximado y depende de la ruta de Cargo Expreso (no se maneja día ni hora exacta).\n- Por favor mantente pendiente de tu teléfono, ya que el repartidor de Cargo Expreso te llamará antes de llegar.\n- Te recomendamos tener el efectivo listo (o encargarlo con alguien de confianza en casa si vas a salir) para recibir tu pedido sin inconvenientes.\n\nCualquier consulta sobre tu envío, escríbenos por este mismo chat.",
                    List.of("{nombre}", "{orden}", "{cantidad}", "{producto}", "{total}", "{direccion}", "{telefono}", "{nota_whatsapp}", "{ventana}")
            ),

            // --- Grupo 5: Casos Especiales y Despacho ---
            new PromptSpec(
                    WHOLESALE_HANDOVER,
                    "Casos Especiales",
                    "Traslado a especialista de mayoreo",
                    "Mensaje cuando el pedido alcanza umbral de mayoreo (≥5 piezas individuales o ≥2 sets).",
                    "Con gusto te ayudamos con tu pedido de {cantidad} de {producto}. Por tratarse de esa cantidad, voy a comunicarte directamente con un especialista de mayoreo por este mismo chat para coordinar todos los detalles contigo. En breve te responderán.",
                    List.of("{cantidad}", "{producto}")
            ),
            new PromptSpec(
                    ASK_CANCEL_REASON,
                    "Casos Especiales",
                    "Pedir motivo de cancelación",
                    "Mensaje cuando el cliente solicita cancelar un pedido activo.",
                    "Con gusto te ayudo a cancelar tu pedido {orden} ({producto}).\n\nPor favor indícame brevemente el motivo de la cancelación para registrarlo en nuestro sistema:",
                    List.of("{orden}", "{producto}")
            ),
            new PromptSpec(
                    DISPATCH_NOTIFICATION,
                    "Casos Especiales",
                    "Mensaje de despacho con guía CAEX",
                    "Plantilla usada para la vista previa y notificación al asignar número de guía en el panel admin.",
                    "Hola {nombre}, tu pedido {orden} ha sido despachado por Cargo Expreso.\nNúmero de guía: {guia}.{observacion}\nPuedes consultar el estado de tu envío con nosotros en cualquier momento.",
                    List.of("{nombre}", "{orden}", "{guia}", "{observacion}")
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
            String group,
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
                    spec.stepKey(), spec.group(), spec.label(), spec.description(),
                    text, spec.defaultText(), spec.variables(), customized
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
        String result = template.replace("\\r\\n", "\n").replace("\\n", "\n");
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
                spec.stepKey(), spec.group(), spec.label(), spec.description(), cleanText, spec.defaultText(),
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
                spec.stepKey(), spec.group(), spec.label(), spec.description(), spec.defaultText(), spec.defaultText(),
                spec.variables(), false
        );
    }
}
