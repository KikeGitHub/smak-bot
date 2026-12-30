package com.smakbot.core.application.service.ai.prompts;

import com.smakbot.core.domain.model.ChatSession;
import com.smakbot.core.domain.model.Tenant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Registro y enrutador ligero de Playbooks Markdown (.md) por dominio comercial.
 * Carga los archivos desde classpath una sola vez al iniciar (0 I/O por turno)
 * y selecciona máximo 2 módulos relevantes para mantener el prompt compacto para gpt-4.1-mini.
 */
@Component
public class PromptPlaybookRegistry {

    private static final Logger log = LoggerFactory.getLogger(PromptPlaybookRegistry.class);

    public static final String MODULE_COTIZACION = "cotizacion";
    public static final String MODULE_VENTA = "venta";
    public static final String MODULE_PAGO = "pago";
    public static final String MODULE_TRACKING = "tracking";
    public static final String MODULE_ENVIOS = "envios";
    public static final String MODULE_MEDIA = "media";
    public static final String MODULE_GARANTIAS = "garantias_soporte";
    public static final int MAX_MODULES_PER_TURN = 2;

    private static final String CORE_PATH = "prompts/core/persona_y_seguridad.md";
    private static final Map<String, String> MODULE_PATHS = Map.of(
            MODULE_COTIZACION, "prompts/modules/cotizacion.md",
            MODULE_VENTA, "prompts/modules/venta.md",
            MODULE_PAGO, "prompts/modules/pago.md",
            MODULE_TRACKING, "prompts/modules/tracking.md",
            MODULE_ENVIOS, "prompts/modules/envios.md",
            MODULE_MEDIA, "prompts/modules/media.md",
            MODULE_GARANTIAS, "prompts/modules/garantias_soporte.md"
    );

    private static final Map<String, String> SECTION_ALIASES = Map.ofEntries(
            Map.entry("cotizacion", MODULE_COTIZACION),
            Map.entry("cotizaciones", MODULE_COTIZACION),
            Map.entry("precio", MODULE_COTIZACION),
            Map.entry("precios", MODULE_COTIZACION),
            Map.entry("descuento", MODULE_COTIZACION),
            Map.entry("rebaja", MODULE_COTIZACION),
            Map.entry("venta", MODULE_VENTA),
            Map.entry("ventas", MODULE_VENTA),
            Map.entry("checkout", MODULE_VENTA),
            Map.entry("mayoreo", MODULE_COTIZACION),
            Map.entry("pago", MODULE_PAGO),
            Map.entry("pagos", MODULE_PAGO),
            Map.entry("bancos", MODULE_PAGO),
            Map.entry("factura", MODULE_PAGO),
            Map.entry("tracking", MODULE_TRACKING),
            Map.entry("rastreo", MODULE_TRACKING),
            Map.entry("pedido", MODULE_TRACKING),
            Map.entry("pedidos", MODULE_TRACKING),
            Map.entry("guia", MODULE_TRACKING),
            Map.entry("envio", MODULE_ENVIOS),
            Map.entry("envios", MODULE_ENVIOS),
            Map.entry("islas", MODULE_ENVIOS),
            Map.entry("cobertura", MODULE_ENVIOS),
            Map.entry("media", MODULE_MEDIA),
            Map.entry("fotos", MODULE_MEDIA),
            Map.entry("imagenes", MODULE_MEDIA),
            Map.entry("video", MODULE_MEDIA),
            Map.entry("garantia", MODULE_GARANTIAS),
            Map.entry("garantias", MODULE_GARANTIAS),
            Map.entry("garantias_soporte", MODULE_GARANTIAS),
            Map.entry("soporte", MODULE_GARANTIAS),
            Map.entry("armado", MODULE_GARANTIAS)
    );

    private final String corePrompt;
    private final Map<String, String> modules;
    private final String bakeryCorePrompt;
    private final Map<String, String> bakeryModules;

    public PromptPlaybookRegistry() {
        this.corePrompt = loadClasspathText(CORE_PATH);
        Map<String, String> loaded = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : MODULE_PATHS.entrySet()) {
            loaded.put(entry.getKey(), loadClasspathText(entry.getValue()));
        }
        this.modules = Collections.unmodifiableMap(loaded);

        this.bakeryCorePrompt = loadClasspathText("prompts/verticals/bakery_mx/core.md");
        Map<String, String> loadedBakery = new LinkedHashMap<>();
        loadedBakery.put(MODULE_COTIZACION, loadClasspathText("prompts/verticals/bakery_mx/modules/cotizacion.md"));
        loadedBakery.put(MODULE_VENTA, loadClasspathText("prompts/verticals/bakery_mx/modules/venta.md"));
        loadedBakery.put(MODULE_ENVIOS, loadClasspathText("prompts/verticals/bakery_mx/modules/envios.md"));
        this.bakeryModules = Collections.unmodifiableMap(loadedBakery);
        log.info("PromptPlaybookRegistry inicializado con core + {} módulos .md (y vertical bakery_mx)", this.modules.size());
    }

    public String getCorePrompt() {
        return corePrompt;
    }

    public String getCorePromptForTenant(Tenant tenant) {
        if (tenant != null && tenant.isBakeryScheduled() && !bakeryCorePrompt.isBlank()) {
            return bakeryCorePrompt;
        }
        return corePrompt;
    }

    public Set<String> availableModules() {
        return modules.keySet();
    }

    public Optional<String> getModule(String section) {
        if (section == null || section.isBlank()) {
            return Optional.empty();
        }
        String canonical = SECTION_ALIASES.get(section.trim().toLowerCase(Locale.ROOT));
        if (canonical == null) {
            return Optional.empty();
        }
        String content = modules.get(canonical);
        return (content != null && !content.isBlank()) ? Optional.of(content) : Optional.empty();
    }

    /**
     * Selecciona hasta 2 módulos .md relevantes al turno actual según el estado de sesión
     * y el texto normalizado del cliente (sin acentos y en minúsculas).
     */
    public List<String> selectModuleNamesForTurn(ChatSession session, String normText) {
        String text = normText != null ? normText.trim() : "";
        Set<String> selected = new LinkedHashSet<>();

        boolean isPureGreeting = text.equals("hola") || text.equals("buenas") || text.equals("buenos dias")
                || text.equals("buenas tardes") || text.equals("buenas noches") || text.equals("saludos");
        if (isPureGreeting && (session == null || !session.inCheckout())) {
            return List.of();
        }

        if (containsAny(text, "garantia", "roto", "rota", "danado", "danada", "quebrad", "faltante",
                "armado", "armar", "instructivo", "manual", "ensambl", "moises")) {
            selected.add(MODULE_GARANTIAS);
        }

        if (containsAny(text, "rastreo", "rastrear", "guia", "caex", "smak-ord", "donde va",
                "mi pedido", "mi orden", "estado de", "estatus", "cancelar pedido", "cancelar orden")) {
            selected.add(MODULE_TRACKING);
        }

        if (containsAny(text, "foto", "fotos", "imagen", "imagenes", "imajenes", "imajen",
                "video", "videos", "videito", "galeria", "en fisico", "en persona", "pero real",
                "las reales", "verlas", "verlo", "fotografia")) {
            selected.add(MODULE_MEDIA);
        }

        if (containsAny(text, "pago", "pagos", "pagar", "transferencia", "banco", "bancos",
                "bac", "banpais", "atlantida", "ficohsa", "tarjeta", "extrafinanciamiento",
                "cuotas", "factura", "rtn", "contra entrega", "efectivo", "deposito")) {
            selected.add(MODULE_PAGO);
        }

        if (containsAny(text, "envio", "envios", "entrega", "entregas", "cargo expreso",
                "forza", "forsa", "dhl", "fedex", "servientrega", "paqueteria",
                "roatan", "utila", "guanaja", "isla", "islas", "sabado", "sabados",
                "cuanto tarda", "cuando llega", "dias habiles", "agencia", "cobertura")) {
            selected.add(MODULE_ENVIOS);
        }

        boolean isPriceOrQuoteQuery = containsAny(text,
                "cuanto", "precio", "presio", "cuesta", "vale", "lo menos", "ultimo precio",
                "a como", "descuento", "rebaja", "cotiz", "mayoreo", "por mayor",
                "otro modelo", "otros modelos", "catalogo");

        boolean inCheckout = session != null
                && (session.inCheckout() || (session.getStep() != null && session.getStep().isCheckout()));

        if (isPriceOrQuoteQuery) {
            selected.add(MODULE_COTIZACION);
        }

        if (inCheckout || selected.isEmpty()
                || containsAny(text, "comprar", "quiero", "kiero", "ordenar", "pedir",
                "disponible", "stock", "color", "colores", "medida", "medidas",
                "silla", "mesa", "escritorio", "hamaca", "mueble", "set",
                "ya no quiero", "dejalo asi", "mejor no")) {
            selected.add(MODULE_VENTA);
        }

        List<String> ordered = new ArrayList<>(selected);
        if (ordered.size() > MAX_MODULES_PER_TURN) {
            return List.copyOf(ordered.subList(0, MAX_MODULES_PER_TURN));
        }
        return List.copyOf(ordered);
    }

    public String renderActivePlaybooks(ChatSession session, String normText) {
        return renderActivePlaybooksForTenant(null, session, normText);
    }

    public String renderActivePlaybooksForTenant(Tenant tenant, ChatSession session, String normText) {
        boolean isBakery = tenant != null && tenant.isBakeryScheduled();
        Map<String, String> sourceMap = isBakery ? bakeryModules : modules;
        List<String> selected = selectModuleNamesForTurn(session, normText);
        if (isBakery && selected.isEmpty() && normText != null && !normText.isBlank()) {
            selected = List.of(MODULE_COTIZACION, MODULE_VENTA);
        }
        if (selected.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String name : selected) {
            String content = sourceMap.getOrDefault(name, isBakery ? "" : modules.get(name));
            if (content != null && !content.isBlank()) {
                sb.append("<playbook section=\"").append(name).append("\">\n")
                        .append(content.trim()).append("\n")
                        .append("</playbook>\n");
            }
        }
        return sb.toString();
    }

    private String loadClasspathText(String path) {
        ClassPathResource resource = new ClassPathResource(path);
        try (InputStream is = resource.getInputStream()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (IOException ex) {
            log.error("No se pudo cargar el playbook Markdown [{}]: {}", path, ex.getMessage());
            return "";
        }
    }

    private boolean containsAny(String norm, String... keywords) {
        for (String kw : keywords) {
            if (norm.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}
