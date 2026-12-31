package com.smakbot.core.application.engine;

import com.smakbot.core.domain.model.Product;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reglas comerciales de entrega, cobertura, sábados, umbrales de transferencia
 * a asesor y sanitización estricta de tono para SMAK en Honduras.
 */
public final class HondurasDeliveryPolicy {

    /**
     * Ciudades específicas donde la entrega con Cargo Expreso tarda entre 1 y 2 días hábiles, lo más seguro.
     * Cualquier otro destino en Honduras maneja entre 2 y 3 días hábiles, lo más seguro.
     */
    private static final List<String> FAST_CITIES_1_2_DAYS = List.of(
            "el progreso",
            "san pedro sula",
            "sps",
            "santa rosa de copan",
            "santa rosa copan",
            "tegucigalpa",
            "tgu",
            "la ceiba",
            "ceiba",
            "choloma"
    );

    private static final Set<String> SATURDAY_TERMS = Set.of(
            "sabado", "sabados", "fin de semana"
    );

    private static final Pattern SPECIFIC_DAY_OR_DATE = Pattern.compile(
            "\\b(lunes|martes|miercoles|jueves|viernes|sabado|sabados|domingo|manana|pasado manana|fecha exacta|dia exacto|dia concreto|ese mismo dia|para el \\d{1,2}|el \\d{1,2} de)\\b"
    );

    private static final Pattern SURROGATE_OR_SYMBOL_EMOJI = Pattern.compile(
            "[\\uD800-\\uDBFF][\\uDC00-\\uDFFF]|[\\u2600-\\u27BF\\u23E9-\\u23FA\\u25AA-\\u25FE\\u2B05-\\u2B55\\uFE00-\\uFE0F\\u200D]"
    );

    private static final Pattern SENTENCE_START_FIJATE = Pattern.compile(
            "(?iu)(^|[.!?\\n]\\s*)f[ií]jate\\s+que\\s*,?\\s*([a-záéíóúüñ])"
    );

    private static final Pattern ANY_FIJATE = Pattern.compile("(?iu)\\bf[ií]jate\\s+que\\s*,?\\s*");

    private static final Pattern SKU_LABEL_PATTERN = Pattern.compile(
            "(?i)\\s*[\\(\\[]?\\bsku\\b\\s*:?\\s*(?=[a-z0-9-]*\\d)[a-z0-9-]+\\s*[\\)\\]]?|\\s*[\\(\\[](?:skm|zgb|zgs|zgm|zgf)-[a-z0-9x-]+\\s*[\\)\\]]|\\b(?:skm|zgb|zgs|zgm|zgf)-[a-z0-9x-]+\\b"
    );

    private static final Pattern OLD_PRICE_PATTERN = Pattern.compile(
            "(?i)\\s*\\((?:antes|precio regular|regular)\\s*:?\\s*~*L?\\.?\\s*[\\d,]+(?:\\.\\d{1,2})?~*\\)"
    );

    private static final Pattern MORE_PHOTOS_HINT_PATTERN = Pattern.compile(
            "(?iu)\\s*\\(?\\s*(?:tenemos|hay)\\s+\\d+\\s+fotos?\\s+m[aá]s\\b[^\\n)]*\\)?(?:\\s*si\\s+deseas?\\s+verlas?[^\\n]*)?",
            Pattern.MULTILINE
    );

    private HondurasDeliveryPolicy() {}

    public static boolean isFastDeliveryCity(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String norm = " " + normalize(text) + " ";
        for (String city : FAST_CITIES_1_2_DAYS) {
            if (norm.contains(" " + city + " ")) {
                return true;
            }
        }
        return false;
    }

    public static String estimateDeliveryWindow(String addressOrCityText) {
        return "entre 1 y 3 días hábiles";
    }

    public static boolean mentionsSaturday(String normText) {
        if (normText == null || normText.isBlank()) {
            return false;
        }
        String padded = " " + normText + " ";
        for (String term : SATURDAY_TERMS) {
            if (padded.contains(" " + term + " ")) {
                return true;
            }
        }
        return false;
    }

    public static boolean mentionsSpecificDate(String normText) {
        if (normText == null || normText.isBlank()) {
            return false;
        }
        return mentionsSaturday(normText) || SPECIFIC_DAY_OR_DATE.matcher(normText).find();
    }

    public static String buildSaturdayReply(String cityOrAddressText) {
        String window = estimateDeliveryWindow(cityOrAddressText);
        return "Con gusto te explico cómo funcionan las entregas en sábado. Cargo Expreso trabaja los sábados solo por un rato (medio día), "
                + "por lo que no podemos asegurarte al 100% que el pedido llegue exactamente ese día, ya que depende directamente de la ruta de la transportadora y manejamos fechas aproximadas ("
                + window + ").\n\n"
                + "Si lo necesitas exclusivamente para el sábado, lo más recomendable es enviarlo a una agencia de Cargo Expreso para que puedas pasar a retirarlo "
                + "(toma en cuenta que no en todos los lugares hay agencias, sino en ciudades específicas con sucursal).\n\n"
                + "Además, ¿tienes pareja o vives con algún familiar o persona de confianza que pueda quedarse en casa para recibir y realizar el pago contra entrega en caso de que el repartidor pase otro día?";
    }

    public static String buildSpecificDateReply(String cityOrAddressText) {
        String window = estimateDeliveryWindow(cityOrAddressText);
        return "Te aclaro con total transparencia: al depender de las rutas de Cargo Expreso no podemos comprometernos en un 100% a entregar en una fecha o día exacto, "
                + "únicamente damos fechas aproximadas. Para tu referencia, el tiempo estimado es de " + window
                + ", y el motorista siempre llama antes de llegar.";
    }

    public static final String SUPPORT_MOISES_NAME = "Moisés";
    public static final String SUPPORT_MOISES_PHONE = "+504 3306-2631";
    public static final String SUPPORT_MOISES_WA_LINK = "https://wa.me/50433062631";

    public static boolean mentionsWarrantyOrDamage(String normText) {
        if (normText == null || normText.isBlank()) return false;
        String padded = " " + normText + " ";
        return padded.contains(" garantia ") || padded.contains(" garantia")
                || padded.contains(" pieza rota ") || padded.contains(" piezas rotas ")
                || padded.contains(" pieza danada ") || padded.contains(" piezas danadas ")
                || padded.contains(" pieza dañada ") || padded.contains(" piezas dañadas ")
                || padded.contains(" pieza faltante ") || padded.contains(" piezas faltantes ")
                || padded.contains(" falta una pieza ") || padded.contains(" faltan piezas ")
                || padded.contains(" vino quebrado ") || padded.contains(" vino rota ")
                || padded.contains(" vino roto ") || padded.contains(" vino defectuoso ")
                || padded.contains(" defecto de fabrica ") || padded.contains(" repuesto ")
                || padded.contains(" reclamo ") || padded.contains(" danada ")
                || padded.contains(" rota ") || padded.contains(" quebrada ")
                || padded.contains(" defectuosa ");
    }

    public static boolean mentionsAssemblyOrManual(String normText) {
        if (normText == null || normText.isBlank()) return false;
        String padded = " " + normText + " ";
        return padded.contains(" armado ") || padded.contains(" como se arma ")
                || padded.contains(" instructivo ") || padded.contains(" manual ")
                || padded.contains(" indicaciones de armado ") || padded.contains(" indicacion de armado ")
                || padded.contains(" dudas de armado ") || padded.contains(" duda de armado ")
                || padded.contains(" como armar ") || padded.contains(" ensamble ")
                || padded.contains(" ensamblado ") || padded.contains(" instrucciones de armado ")
                || padded.contains(" indicaciones ") || padded.contains(" ensamblar ");
    }

    public static String buildWarrantyAndAssemblyReply() {
        return "Para atención de garantías por piezas rotas, dañadas o faltantes, así como dudas de armado de productos, instructivos o indicaciones de ensamble, por favor comunícate directamente con nuestro encargado de soporte y armado, "
                + SUPPORT_MOISES_NAME + ", al " + SUPPORT_MOISES_PHONE + " (" + SUPPORT_MOISES_WA_LINK + "). "
                + "Con gusto te atenderá para resolver cualquier detalle de inmediato.";
    }

    /**
     * Regla de negocio por volumen:
     * - Para productos SET (los SKUs incluirán la palabra SET, o el nombre 'Set'):
     *   Umbral: a partir de 2 unidades (2 sets o más) -> transferir a especialista de mayoreo.
     * - Para productos individuales (cualquier SKU que no incluya la palabra SET):
     *   Mismo precio fijo hasta 4 piezas (1 a 4 piezas).
     *   Umbral de mayoreo: a partir de 5 piezas (5 sillas o más) -> transferir a especialista de mayoreo.
     *   1 a 4 unidades individuales se venden al mismo precio regular sin transferir a mayoreo.
     */
    public static int humanHandoverThreshold(Product product) {
        return humanHandoverThreshold(product, null);
    }

    public static int humanHandoverThreshold(Product product, List<Product> catalog) {
        return isSetProduct(product) ? 2 : 5;
    }

    public static boolean isSetProduct(Product product) {
        if (product == null) {
            return false;
        }
        String upperSku = product.sku() != null ? product.sku().toUpperCase(Locale.ROOT).trim() : "";
        if (upperSku.contains("SET")) {
            return true;
        }
        String normName = normalize(product.name());
        return normName.startsWith("set ")
                || normName.contains(" set ")
                || normName.startsWith("kit ")
                || normName.contains(" kit ");
    }

    public static boolean isSetOrDualIndividualProduct(Product product, List<Product> catalog) {
        return isSetProduct(product);
    }

    public static String buildHumanHandoverForQuantityReply(Product product, int requestedQty) {
        String prodName = product != null ? product.name() : "este producto";
        boolean isSet = isSetProduct(product);
        String unitWord = isSet ? (requestedQty == 1 ? "set" : "sets") : (requestedQty == 1 ? "unidad" : "unidades");
        return "Con gusto te ayudamos con tu pedido de " + requestedQty + " " + unitWord + " de " + prodName + ". "
                + "Por tratarse de esa cantidad, voy a comunicarte directamente con un especialista de mayoreo por este mismo chat para coordinar todos los detalles contigo. "
                + "En breve te responderán.";
    }

    public static String buildNoPhotosAvailableReply(Product product) {
        String name = product != null ? product.name() : "este modelo";
        return "De momento no contamos con fotos disponibles de " + name + ". "
                + "Sin embargo, viene con sus especificaciones y acabados de fábrica garantizados. ¿Te gustaría realizar tu pedido o prefieres consultar otro modelo?";
    }

    public static String buildFinalOrderConfirmation(
            String recipientName,
            String orderNumber,
            String quantityLabel,
            String productName,
            BigDecimal total,
            String deliveryAddress,
            String customerPhone
    ) {
        String window = estimateDeliveryWindow(deliveryAddress);
        return "Muchas gracias, " + recipientName + ". Tu pedido " + orderNumber + " ha quedado registrado.\n\n"
                + "- Producto: " + quantityLabel + " de " + productName + "\n"
                + "- Total a pagar contra entrega: " + Money.lempiras(total) + " (Envío gratis)\n"
                + "- Dirección: " + deliveryAddress + "\n"
                + "- Teléfono: " + customerPhone + "\n"
                + "- Entrega estimada: " + window + "\n\n"
                + "Aviso importante para tu entrega:\n"
                + "- El tiempo de " + window + " es aproximado y depende de la ruta de Cargo Expreso (no se maneja día ni hora exacta).\n"
                + "- Por favor mantente pendiente de tu teléfono, ya que el repartidor de Cargo Expreso te llamará antes de llegar.\n"
                + "- Te recomendamos tener el efectivo listo (o encargarlo con alguien de confianza en casa si vas a salir) para recibir tu pedido sin inconvenientes.\n\n"
                + "Cualquier consulta sobre tu envío, escríbenos por este mismo chat.";
    }

    /**
     * Limpia de forma determinista emojis, asteriscos de negrita, "Fíjate que", SKUs internos
     * y precios anteriores antes de entregar cualquier mensaje al cliente.
     */
    public static String sanitizeCustomerReply(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return "";
        }
        String text = rawText
                .replace("\\r\\n", "\n")
                .replace("\\n", "\n");

        // 1. Eliminar emojis y símbolos decorativos manteniendo caracteres del español y viñetas normales
        text = SURROGATE_OR_SYMBOL_EMOJI.matcher(text).replaceAll("");

        // 2. Convertir viñetas markdown '* item' en '- item' y retirar negritas/cursivas '**' y '*'
        text = text.replaceAll("(?m)^[ \\t]*\\*[ \\t]+", "- ");
        text = text.replaceAll("\\*\\*([^*\\r\\n]+)\\*\\*", "$1");
        text = text.replaceAll("\\*([^*\\r\\n]+)\\*", "$1");
        text = text.replaceAll("~~([^~\\r\\n]+)~~", "$1");
        text = text.replace("*", "");

        // 3. Eliminar "Fíjate que" cuidando mayúscula inicial tras signo o inicio de frase
        Matcher m = SENTENCE_START_FIJATE.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + m.group(2).toUpperCase(Locale.ROOT)));
        }
        m.appendTail(sb);
        text = ANY_FIJATE.matcher(sb.toString()).replaceAll("");

        // 4. Ocultar códigos SKU internos, precios anteriores y avisos no solicitados de fotos extra
        text = SKU_LABEL_PATTERN.matcher(text).replaceAll("");
        text = OLD_PRICE_PATTERN.matcher(text).replaceAll("");
        text = MORE_PHOTOS_HINT_PATTERN.matcher(text).replaceAll("");

        // 4b. Quitar terminología de 'asesor humano' / 'humano', límites numéricos y cambiar por 'especialista de mayoreo'
        text = text.replaceAll("(?i)\\b(?:un\\s+)?asesor\\s+humano\\b", "un especialista de mayoreo");
        text = text.replaceAll("(?i)\\b(?:un\\s+)?agente\\s+humano\\b", "un especialista de mayoreo");
        text = text.replaceAll("(?i)\\btransferir\\s+a\\s+un\\s+humano\\b", "comunicarte con un especialista de mayoreo");
        text = text.replaceAll("(?i)\\b(?:el\\s+l[ií]mite\\s+de\\s+traslado|el\\s+l[ií]mite)\\s+es\\s+de\\s+[^.]*\\.?\\s*", "");
        text = text.replaceAll("(?i),?\\s*ya\\s+que\\s+se\\s+supera\\s+el\\s+l[ií]mite\\s+de\\s+\\d+\\s+unidades?\\.?", ".");
        text = text.replaceAll("(?i)\\bpor\\s+lo\\s+tanto\\s*,?\\s*voy\\s+a\\s+comunicarte", "Voy a comunicarte");

        // 4c. Erradicar ofertas erróneas de especialista de mayoreo para pedidos de 1 a 4 piezas (mismo precio hasta 4 piezas)
        text = text.replaceAll("(?i)(?:si\\s+(?:deseas|gustas|quieres),?\\s*)?(?:puedo\\s+(?:ayudarte\\s+a\\s+|te\\s+puedo\\s+)?|voy\\s+a\\s+)?(?:conectar|conectarte|canalizar|canalizarte|comunicar|comunicarte)(?:\\s+con)?\\s+(?:un\\s+)?especialista\\s+de\\s+mayoreo\\s+para[^.!?]*[1-4]\\s+(?:sillas?|unidades?|piezas?|sets?)[^.!?]*[.!?]?(?:\\s*¿(?:te\\s+gustar[ií]a|deseas)\\s+proceder\\?)?", "");
        text = text.replaceAll("(?i)(?:si deseas,?\\s*)?(?:puedo ayudarte a\\s+)?canalizar(?:te)? a mayoreo para [1-4]\\s+(?:sillas?|unidades?|piezas?)\\.?\\s*(?:¿te gustar[ií]a proceder\\?)?", "");

        // 4d. Simplificar saludos excesivamente largos
        text = text.replaceAll("(?i)^hola,?\\s*¿en\\s+qu[eé]\\s+puedo\\s+ayudarte\\s+hoy\\s+(?:con\\s+nuestro\\s+cat[aá]logo(?:\\s+de\\s+muebles)?|sobre\\s+nuestros\\s+productos|con\\s+nuestros\\s+servicios)\\??", "Hola, ¿en qué puedo ayudarte?");

        // 4e. Reemplazar 'cancelas' / 'cancela' referidos a pago por 'pagas' / 'paga'
        text = text.replaceAll("(?i)\\b(?:solo\\s+)?cancelas\\s+el\\s+valor\\b", "solo pagas el valor");
        text = text.replaceAll("(?i)\\bcancelas\\s+el\\s+valor\\s+del\\s+producto\\b", "pagas el valor del producto");
        text = text.replaceAll("(?i)\\b(?:solo\\s+)?cancelas\\s+al\\s+recibir(?:lo)?\\b", "solo pagas al recibirlo");
        text = text.replaceAll("(?i)\\bSolo\\s+cancelas\\b", "Solo pagas");
        text = text.replaceAll("(?i)\\bsolo\\s+cancelas\\b", "solo pagas");
        text = text.replaceAll("(?i)\\bcancelas\\s+en\\s+efectivo\\b", "pagas en efectivo");
        text = text.replaceAll("(?i)\\bcancela\\s+en\\s+efectivo\\b", "paga en efectivo");
        text = text.replaceAll("(?i)\\bcancelas\\s+al\\s+recibir\\b", "pagas al recibir");
        text = text.replaceAll("(?i)\\bse\\s+cancela\\s+al\\s+recibir(?:lo)?\\b", "se paga al recibir");

        // 4f. Unificar cualquier rango de entrega viejo o alucinado (1 a 2, 2 a 3, 1 a 4 días) a "1 a 3 días hábiles"
        text = text.replaceAll("(?iu)\\bentre\\s+(?:1\\s+y\\s+2|2\\s+y\\s+3|1\\s+y\\s+4)\\s+d[ií]as\\s+h[aá]biles(?:,\\s*lo\\s+m[aá]s\\s+seguro)?", "entre 1 y 3 días hábiles");
        text = text.replaceAll("(?iu)\\b(?:1\\s*(?:a|-)\\s*2|2\\s*(?:a|-)\\s*3|1\\s*(?:a|-)\\s*4)\\s+d[ií]as(?:\\s+h[aá]biles)?", "1 a 3 días hábiles");

        // 5. Normalizar espacios huérfanos por la limpieza sin destruir saltos de línea
        text = text.replaceAll("[ \\t]{2,}", " ");
        text = text.replaceAll(" +([.,!?:;])", "$1");
        text = text.replaceAll("(?m)^[ \\t]+|[ \\t]+$", "");
        // 5b. Separar claramente viñetas y preguntas de cierre para lectura limpia en WhatsApp
        text = text.replaceAll("(?m)^(- [^\\n]+?)\\s+(¿[^\\n]+)$", "$1\n\n$2");
        text = text.replaceAll("(?m)^(- [^\\n]+)\\n(?![ \\t]*[-•\\*]|\\s*$)", "$1\n\n");
        text = text.replaceAll("\\n{3,}", "\n\n");
        return text.trim();
    }

    public static String normalize(String input) {
        if (input == null) {
            return "";
        }
        String n = Normalizer.normalize(input, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ").replaceAll("\\s+", " ").trim();
    }

    /**
     * Convierte medidas expresadas en centímetros (ej. "180 x 120 x 30 cm" o "130 × 52") a pulgadas para Honduras.
     */
    public static String formatDimensionsForHonduras(String rawDimensions) {
        if (rawDimensions == null || rawDimensions.isBlank()) {
            return "Estándar";
        }
        String lower = rawDimensions.toLowerCase(Locale.ROOT);
        if (lower.contains("pulgada") || lower.contains("\"") || lower.contains(" in")) {
            return rawDimensions;
        }
        Matcher m = Pattern.compile("(\\d+(?:[.,]\\d+)?)").matcher(rawDimensions);
        StringBuffer sb = new StringBuffer();
        boolean convertedAny = false;
        while (m.find()) {
            try {
                double val = Double.parseDouble(m.group(1).replace(',', '.'));
                // Convertir valores típicos en cm (> 5) a pulgadas (cm / 2.54)
                if (val >= 5.0 && val <= 600.0) {
                    double inches = Math.round((val / 2.54) * 10.0) / 10.0;
                    String fmt = (inches == Math.floor(inches))
                            ? String.valueOf((long) inches)
                            : String.format(Locale.US, "%.1f", inches);
                    m.appendReplacement(sb, fmt);
                    convertedAny = true;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (!convertedAny) {
            return rawDimensions;
        }
        m.appendTail(sb);
        String converted = sb.toString()
                .replaceAll("(?i)\\b(?:cm|cent[ií]metros?)\\b", "")
                .replaceAll("\\s+", " ")
                .trim();
        return converted + " pulgadas";
    }

    /**
     * Convierte pesos/capacidades en kilogramos (ej. "130 kg", "80 kilogramos") a libras para Honduras.
     */
    public static String formatWeightForHonduras(String rawWeight) {
        if (rawWeight == null || rawWeight.isBlank()) {
            return "N/A";
        }
        String lower = rawWeight.toLowerCase(Locale.ROOT);
        if (lower.contains("libra") || lower.contains("lb")) {
            return rawWeight;
        }
        Matcher m = Pattern.compile("(?i)(\\d+(?:[.,]\\d+)?)\\s*(?:kg|kgs|kilos?|kilogramos?)\\b").matcher(rawWeight);
        StringBuffer sb = new StringBuffer();
        boolean convertedAny = false;
        while (m.find()) {
            try {
                double kg = Double.parseDouble(m.group(1).replace(',', '.'));
                long lbs = Math.round(kg * 2.20462);
                m.appendReplacement(sb, lbs + " libras");
                convertedAny = true;
            } catch (NumberFormatException ignored) {
            }
        }
        if (!convertedAny) {
            return rawWeight;
        }
        m.appendTail(sb);
        return sb.toString().replaceAll("\\s+", " ").trim();
    }
}
