package com.smakbot.core.application.engine;

import com.smakbot.core.domain.model.GeoLocation;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validaciones deterministas estrictas para datos de pedidos y facturación en Honduras.
 */
public final class HondurasOrderValidator {

    private static final Pattern ALPHA_WORD = Pattern.compile(".*\\p{L}{2,}.*");
    private static final Pattern CONTAINS_DIGIT = Pattern.compile(".*\\d.*");
    private static final Pattern URL_PATTERN = Pattern.compile("https?://\\S+|www\\.\\S+", Pattern.CASE_INSENSITIVE);
    private static final Pattern PHONE_CONTIGUOUS = Pattern.compile("(?<![\\d.])(\\+?\\(?\\d(?:[\\s\\-()]?\\d){6,14})(?![\\d.])");
    private static final Pattern REPEATED_DIGITS = Pattern.compile("^(\\d)\\1+$");
    private static final Pattern RTN_14_DIGITS = Pattern.compile("^\\d{14}$");

    private static final Set<String> NON_NAME_WORDS = Set.of(
            "hola", "buenas", "si", "no", "ok", "okay", "dale", "listo", "claro",
            "quiero", "kiero", "precio", "cuanto", "confirmar", "cancelar", "gracias",
            "menu", "reiniciar", "nombre", "yo", "consumidor", "final", "factura"
    );

    /** Palabras que invalidan una frase como nombre propio (intenciones de compra, direcciones, preguntas, paqueterías, ciudades, productos). */
    private static final Set<String> FORBIDDEN_NAME_TOKENS = Set.of(
            "quiero", "kiero", "necesito", "busco", "deseo", "dame", "mandame", "manda", "enviar", "envio",
            "envian", "envias", "mandan", "mandas", "entrega", "entregas", "entregar", "entregan", "haces", "hacen",
            "trabajan", "trabajas", "puedes", "pueden", "puedo", "tienen", "tienes", "aceptan", "acepta", "cobran",
            "tardan", "llega", "llegan", "sirves", "funciona", "ayuda", "pregunte", "preguntar", "respondiste", "contestaste",
            "pedido", "orden", "ordenar", "comprar", "compra", "modificar", "cambiar", "corregir", "actualizar",
            "cancelar", "confirmar", "precio", "cuanto", "cuesta", "vale", "total", "con", "por", "para", "si", "que",
            "silla", "sillas", "mesa", "mesas", "escritorio", "mueble", "muebles", "hamaca", "columpio", "set",
            "unidad", "unidades", "pieza", "piezas", "foto", "fotos", "video", "videos", "catalogo",
            "muestra", "muestrame", "mostrar", "ensename", "ver", "verlo", "verla", "verlos", "verlas",
            "imagen", "imagenes", "imajen", "imajenes", "fotografia", "fotografias", "galeria",
            "pulgada", "pulgadas", "centimetro", "centimetros", "cm", "metro", "metros",
            "libra", "libras", "kilo", "kilos", "kilogramo", "kilogramos", "kg",
            "cuerina", "cuero", "material", "materiales", "manual",
            "color", "colores", "medida", "medidas", "modelo", "modelos", "otro", "otra", "otros", "otras",
            "disponible", "disponibles", "stock", "descuento", "rebaja", "menos", "mas", "envios", "isla", "islas", "guanaja",
            "direccion", "ubicacion", "calle", "avenida", "ave", "colonia", "barrio", "residencial", "casa",
            "bloque", "edificio", "agencia", "cargo", "expreso", "caex", "forza", "forsa", "dhl", "fedex",
            "servientrega", "paqueteria", "transportadora", "encomienda", "honduras", "ciudad", "municipio",
            "tegucigalpa", "ceiba", "choloma", "comayagua", "cortes", "roatan", "utila", "progreso", "sps",
            "whatsapp", "whats", "watsapp", "wasap", "whasapp", "llamadas", "llamada", "telefono", "celular", "numero", "linea", "saldo",
            "factura", "rtn", "efectivo", "transferencia", "tarjeta", "garantia", "armado", "mayoreo",
            "hola", "buenas", "buenos", "dias", "tardes", "noches", "gracias", "favor", "solo",
            "eres", "ia", "bot", "robot", "maquina", "humano", "persona", "real", "asesor"
    );

    private static final Set<String> FORBIDDEN_NAME_PHRASES = Set.of(
            "san pedro", "puerto cortes", "la ceiba", "el progreso", "santa rosa",
            "cargo expreso", "por favor", "solo whatsapp", "la entrega", "el envio",
            "te pregunte", "eres una", "no me", "entregas con", "haces envios"
    );

    private static final Pattern MULTI_SLOT_NAME_SPLIT = Pattern.compile(
            "(?i)(?:,|\\s+y\\s+|\\s+pero\\s+|\\s+para\\s+)\\s*(?:(?:mi\\s+)?(?:direcci[oó]n|tel[eé]fono|cel(?:ular)?|n[uú]mero|whatsapp)|quiero|kiero|necesito|dame|m[aá]ndame|env[ií]a|ser[ií]an|son|en\\s+la\\s+col|en\\s+barrio|en\\s+san\\s+pedro|en\\s+tegucigalpa|solo\\s+whats|¿|\\?).*"
                    + "|(?:,|\\s+y\\s+|\\s+)(?:\\+?504[-\\s]?)?[23789]\\d{3}[-\\s]?\\d{4}.*"
    );

    private static final Set<String> VAGUE_ADDRESSES = Set.of(
            "tegucigalpa", "san pedro sula", "san pedro", "sps", "la ceiba", "choluteca", "comayagua",
            "puerto cortes", "danli", "progreso", "el progreso", "honduras", "mi casa",
            "casa", "aqui", "mi trabajo", "trabajo", "oficina", "agencia", "cargo expreso",
            "no se", "pendiente"
    );

    private HondurasOrderValidator() {}

    public static String extractCleanFullName(String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim()
                .replaceAll("^(?i)(mi nombre es|me llamo|soy|a nombre de|nombre completo[:\\s]*|nombre[:\\s]*|destinatario[:\\s]*)\\s+", "")
                .replaceAll("\\s+", " ")
                .trim();
        // Si el mensaje trae nombre + otro dato ("Adrián García, quiero dos"), aislar el segmento del nombre
        cleaned = MULTI_SLOT_NAME_SPLIT.matcher(cleaned).replaceFirst("").trim();
        cleaned = cleaned.replaceAll("[,.;:]+$", "").trim();
        return cleaned;
    }

    public static boolean isValidFullName(String raw) {
        String clean = extractCleanFullName(raw);
        if (clean.length() < 5 || clean.length() > 80) return false;
        if (CONTAINS_DIGIT.matcher(clean).matches()) return false;
        if (clean.contains("?") || clean.contains("¿") || clean.contains("http")) return false;

        String norm = normalize(clean);
        if (NON_NAME_WORDS.contains(norm)) return false;

        for (String phrase : FORBIDDEN_NAME_PHRASES) {
            if (norm.contains(phrase)) return false;
        }

        String[] parts = clean.split("\\s+");
        if (parts.length < 2 || parts.length > 6) return false;

        // Rechazar frases que inician con preposición o artículo suelto (ej. "en pulgadas", "de madera", "sin respaldo")
        String firstToken = normalize(parts[0]);
        if (Set.of("en", "de", "del", "la", "el", "los", "las", "un", "una", "sin", "al", "como", "mas", "muy", "solo", "todo", "todos", "todas").contains(firstToken)) {
            return false;
        }

        int validParts = 0;
        for (String p : parts) {
            String normToken = normalize(p);
            if (FORBIDDEN_NAME_TOKENS.contains(normToken)) {
                return false;
            }
            String stripped = p.replaceAll("[^\\p{L}]", "");
            if (stripped.length() >= 2 && ALPHA_WORD.matcher(stripped).matches()) {
                validParts++;
            }
        }
        return validParts >= 2;
    }

    public static boolean isAgencyAddress(String raw) {
        if (raw == null) return false;
        String norm = normalize(raw);
        return norm.contains("agencia") || norm.contains("sucursal") || norm.contains("oficina")
                || norm.contains("ocurre") || norm.contains("punto caex") || norm.contains("cargo expreso");
    }

    private static final Set<String> HONDURAS_LOCATIONS = Set.of(
            "tegucigalpa", "tgu", "comayaguela", "san pedro sula", "san pedro", "sps",
            "la ceiba", "ceiba", "choloma", "el progreso", "progreso", "puerto cortes",
            "villanueva", "la lima", "cofradia", "omoa", "tela", "santa rosa de copan",
            "santa rosa", "copan", "comayagua", "siguatepeque", "choluteca", "danli",
            "juticalpa", "catacamas", "olanchito", "tocoa", "saba", "trujillo",
            "santa barbara", "gracias", "intibuca", "la esperanza", "la paz", "marcala",
            "nacaome", "san lorenzo", "el paraiso", "yuscaran", "ocotepeque", "yoro",
            "atlantida", "cortes", "francisco morazan", "olancho", "valle", "lempira",
            "colon", "gracias a dios", "islas de la bahia", "roatan", "utila", "guanaja",
            "talanga", "valle de angeles", "santa lucia", "zambrano", "tamara", "amarateca",
            "guaimaca", "lepaterique", "potrerillos", "pimienta", "san manuel",
            "santa cruz de yojoa", "yojoa", "pena blanca", "sonaguera", "bonito oriental",
            "morazan", "trinidad", "quimistan", "macuelizo", "la entrada", "nueva arcadia",
            "cucuyagua", "corquin", "san marcos", "jesus de otoro", "taulabe", "el negrito",
            "santa rita", "las vegas", "amapala", "pespire", "el triunfo", "marcovia",
            "san marcos de colon", "el porvenir", "arizona", "esparta", "jutiapa",
            "puerto lempira", "honduras", "ciudad", "municipio", "departamento", "depto"
    );

    public static boolean hasHondurasLocation(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String padded = " " + normalize(raw) + " ";
        for (String loc : HONDURAS_LOCATIONS) {
            if (padded.contains(" " + loc + " ")) {
                return true;
            }
        }
        return false;
    }

    public static boolean isPartialStreetReference(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String trimmed = raw.trim();
        if (trimmed.contains("?") || trimmed.contains("¿")) return false;
        String norm = normalize(trimmed);
        if (VAGUE_ADDRESSES.contains(norm) || containsQuestionKeyword(norm)) return false;
        if (hasHondurasLocation(trimmed)) return false;
        String[] words = trimmed.split("\\s+");
        return trimmed.length() >= 6 && words.length >= 2;
    }

    public static boolean isValidHondurasAddress(String raw, GeoLocation loc) {
        if (loc != null && loc.lat() != null && loc.lng() != null) {
            return true;
        }
        if (raw == null || raw.isBlank()) return false;
        String trimmed = raw.trim();
        if (trimmed.contains("?") || trimmed.contains("¿")) return false;

        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.contains("maps.google") || lower.contains("maps.app.goo.gl") || lower.contains("goo.gl/maps")) {
            return true;
        }

        String norm = normalize(trimmed);
        if (VAGUE_ADDRESSES.contains(norm)) return false;
        if (containsQuestionKeyword(norm)) return false;

        String[] words = trimmed.split("\\s+");
        if (isAgencyAddress(trimmed)) {
            return trimmed.length() >= 12 && words.length >= 2 && (hasHondurasLocation(trimmed) || words.length >= 4);
        }

        // Dirección domiciliaria Honduras: requiere referencia (10+ chars, 2+ palabras) Y ciudad/municipio/departamento
        return trimmed.length() >= 10 && words.length >= 2 && hasHondurasLocation(trimmed);
    }

    /**
     * Detecta si el cliente indicó que su número únicamente recibe llamadas por WhatsApp
     * (sin línea celular tradicional / sin saldo).
     */
    public static boolean isWhatsappOnlyMention(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String norm = normalize(raw);
        return norm.contains("solo whatsapp")
                || norm.contains("solo watsapp")
                || norm.contains("solo wasap")
                || norm.contains("solo whasapp")
                || norm.contains("solo whats")
                || norm.contains("solo por whatsapp")
                || norm.contains("solo por watsapp")
                || norm.contains("solo por wasap")
                || norm.contains("solo por whats")
                || norm.contains("solo llamadas de whatsapp")
                || norm.contains("solo llamadas por whatsapp")
                || norm.contains("llamadas de whatsapp")
                || norm.contains("llamadas por whatsapp")
                || norm.contains("unicamente whatsapp")
                || norm.contains("unicamente por whatsapp")
                || norm.contains("sin linea")
                || norm.contains("no tiene linea")
                || norm.contains("no tengo linea")
                || norm.contains("sin saldo")
                || norm.contains("no tiene saldo")
                || norm.contains("no recibe llamadas")
                || norm.contains("solo wa");
    }

    /**
     * Extrae una pista de ciudad/zona de entrega si el cliente dijo algo como
     * "Quiero la entrega en San Pedro" antes de dar su dirección completa.
     */
    public static Optional<String> extractCityHint(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String norm = normalize(raw);
        Map<String, String> cities = Map.ofEntries(
                Map.entry("san pedro sula", "San Pedro Sula"),
                Map.entry("san pedro", "San Pedro Sula"),
                Map.entry("sps", "San Pedro Sula"),
                Map.entry("tegucigalpa", "Tegucigalpa"),
                Map.entry("tgu", "Tegucigalpa"),
                Map.entry("comayaguela", "Comayagüela"),
                Map.entry("la ceiba", "La Ceiba"),
                Map.entry("puerto cortes", "Puerto Cortés"),
                Map.entry("choloma", "Choloma"),
                Map.entry("el progreso", "El Progreso"),
                Map.entry("santa rosa de copan", "Santa Rosa de Copán"),
                Map.entry("comayagua", "Comayagua"),
                Map.entry("choluteca", "Choluteca"),
                Map.entry("danli", "Danlí"),
                Map.entry("siguatepeque", "Siguatepeque"),
                Map.entry("juticalpa", "Juticalpa"),
                Map.entry("villanueva", "Villanueva"),
                Map.entry("tela", "Tela"),
                Map.entry("la lima", "La Lima"),
                Map.entry("omoa", "Omoa"),
                Map.entry("cofradia", "Cofradía"),
                Map.entry("catacamas", "Catacamas"),
                Map.entry("olanchito", "Olanchito"),
                Map.entry("tocoa", "Tocoa"),
                Map.entry("saba", "Sabá"),
                Map.entry("trujillo", "Trujillo"),
                Map.entry("santa barbara", "Santa Bárbara"),
                Map.entry("gracias", "Gracias"),
                Map.entry("la esperanza", "La Esperanza"),
                Map.entry("intibuca", "Intibucá"),
                Map.entry("la paz", "La Paz"),
                Map.entry("marcala", "Marcala"),
                Map.entry("nacaome", "Nacaome"),
                Map.entry("san lorenzo", "San Lorenzo"),
                Map.entry("el paraiso", "El Paraíso"),
                Map.entry("ocotepeque", "Ocotepeque"),
                Map.entry("yoro", "Yoro"),
                Map.entry("roatan", "Roatán"),
                Map.entry("utila", "Útila"),
                Map.entry("guanaja", "Guanaja"),
                Map.entry("talanga", "Talanga"),
                Map.entry("valle de angeles", "Valle de Ángeles"),
                Map.entry("santa lucia", "Santa Lucía"),
                Map.entry("santa cruz de yojoa", "Santa Cruz de Yojoa")
        );
        String padded = " " + norm + " ";
        for (Map.Entry<String, String> e : cities.entrySet()) {
            if (padded.contains(" " + e.getKey() + " ")) {
                return Optional.of(e.getValue());
            }
        }
        return Optional.empty();
    }

    public static Optional<String> normalizeAndValidatePhone(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        // Ignorar URLs (ej. enlaces de Google Maps con coordenadas numéricas)
        String cleaned = URL_PATTERN.matcher(raw).replaceAll(" ");
        Matcher m = PHONE_CONTIGUOUS.matcher(cleaned);
        if (!m.find()) {
            return Optional.empty();
        }
        String matched = m.group(1).trim();
        boolean hasPlus = matched.startsWith("+");
        String digits = matched.replaceAll("\\D", "");
        if (digits.length() < 7 || digits.length() > 15) {
            return Optional.empty();
        }
        if (REPEATED_DIGITS.matcher(digits).matches() || isTrivialSequentialPhone(digits)) {
            return Optional.empty();
        }
        // Formato amigable XXXX-XXXX para números locales de 8 dígitos o +504 + 8 dígitos
        if (digits.length() == 11 && digits.startsWith("504")) {
            String local = digits.substring(3);
            return Optional.of(local.substring(0, 4) + "-" + local.substring(4));
        }
        if (digits.length() == 8 && !hasPlus) {
            return Optional.of(digits.substring(0, 4) + "-" + digits.substring(4));
        }
        return Optional.of(hasPlus ? "+" + digits : digits);
    }

    private static boolean isTrivialSequentialPhone(String digits) {
        if (digits == null || digits.isEmpty()) return false;
        if ("123456789012345".startsWith(digits) || "012345678901234".startsWith(digits)) {
            return true;
        }
        return "87654321".equals(digits)
                || "9876543210".equals(digits)
                || "0987654321".equals(digits);
    }

    public static boolean isValidHondurasPhone(String raw) {
        return normalizeAndValidatePhone(raw).isPresent();
    }

    public static Optional<Boolean> parseInvoiceDecision(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String norm = normalize(raw);
        if (norm.isBlank()) return Optional.empty();

        // Evaluar primero rechazo explícito ("Consumidor final, no necesito RTN")
        if (norm.equals("no")
                || norm.startsWith("no ")
                || norm.contains(" no ")
                || norm.contains("sin factura")
                || norm.contains("consumidor final")
                || norm.contains("no necesito")
                || norm.contains("no quiero")
                || norm.contains("no ocupo")
                || norm.contains("no gracias")
                || norm.contains("particular")) {
            return Optional.of(Boolean.FALSE);
        }

        if (norm.equals("si")
                || norm.startsWith("si ")
                || norm.contains(" si ")
                || norm.contains("claro")
                || norm.contains("por supuesto")
                || norm.contains("quiero factura")
                || norm.contains("con factura")
                || norm.contains("con rtn")
                || norm.contains("ocupo factura")
                || norm.contains("necesito factura")
                || norm.contains("requiero factura")
                || norm.equals("factura")
                || norm.equals("rtn")) {
            return Optional.of(Boolean.TRUE);
        }
        return Optional.empty();
    }

    /**
     * Detecta si el cliente solicitó explícitamente factura con RTN por iniciativa propia.
     * Si la niega ("sin factura", "consumidor final"), retorna false.
     */
    public static boolean explicitInvoiceRequested(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String norm = normalize(raw);
        if (norm.isBlank()) return false;
        if (norm.contains("sin factura")
                || norm.contains("no quiero factura")
                || norm.contains("no necesito factura")
                || norm.contains("no ocupo factura")
                || norm.contains("no requiero factura")
                || norm.contains("consumidor final")) {
            return false;
        }
        return norm.contains("factura")
                || norm.contains("rtn")
                || norm.contains("credito fiscal")
                || norm.contains("comprobante fiscal");
    }

    public static Optional<String> normalizeAndValidateRtn(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String stripped = raw.replaceAll("[\\s-]", "").trim();
        Matcher m = Pattern.compile("(\\d{14})").matcher(stripped);
        if (!RTN_14_DIGITS.matcher(stripped).matches()) {
            // Permitir extraer 14 dígitos si escribió "Mi RTN es 08011990123456", siempre que no contenga basura mezclada
            if (stripped.matches("(?i)(?:mirtnes|rtn|es|:)*(\\d{14})") && m.find()) {
                stripped = m.group(1);
            } else {
                return Optional.empty();
            }
        }
        if ("00000000000000".equals(stripped)) {
            return Optional.empty();
        }
        return Optional.of(stripped);
    }

    public static boolean isValidHondurasRtn(String raw) {
        return normalizeAndValidateRtn(raw).isPresent();
    }

    public static String extractCleanBusinessName(String raw) {
        if (raw == null) return "";
        return raw.trim()
                .replaceAll("^(?i)(raz[oó]n social[:\\s]*|empresa[:\\s]*|nombre comercial[:\\s]*|a nombre de[:\\s]*)\\s*", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    public static boolean isValidBusinessName(String raw) {
        String clean = extractCleanBusinessName(raw);
        if (clean.length() < 3 || clean.length() > 150) return false;
        if (clean.contains("?") || clean.contains("¿")) return false;
        if (clean.matches("^\\d+$")) return false;
        String norm = normalize(clean);
        return !NON_NAME_WORDS.contains(norm) && !"na".equals(norm) && !"n a".equals(norm) && ALPHA_WORD.matcher(clean).matches();
    }

    public static boolean isValidCancellationReason(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String trimmed = raw.trim();
        if (trimmed.length() < 4) return false;
        String norm = normalize(trimmed);
        if (Set.of("cancelar", "cancelar pedido", "cancela", "si", "no", "ok", "nada").contains(norm)) {
            return false;
        }
        return ALPHA_WORD.matcher(trimmed).matches();
    }

    public static boolean containsQuestionKeyword(String norm) {
        if (norm == null || norm.isBlank()) return false;
        String padded = " " + norm + " ";
        return norm.contains("cuanto vale") || norm.contains("cuanto cuesta") || norm.contains("cuanto por")
                || norm.contains("precio") || norm.contains("envio gratis") || norm.contains("horario")
                || norm.contains("tienen stock") || norm.contains("pregunte") || norm.contains("no me respond")
                || norm.contains("no me contest") || norm.contains("entregas con") || norm.contains("entregan con")
                || norm.contains("haces envios") || norm.contains("hacen envios") || norm.contains("trabajan con")
                || norm.contains("aceptan tarjeta") || norm.contains("cuenta bancaria") || norm.contains("fotos reales")
                || padded.contains(" forza ") || padded.contains(" forsa ") || padded.contains(" dhl ")
                || padded.contains(" fedex ") || padded.contains(" servientrega ")
                || padded.contains(" eres ia ") || padded.contains(" eres una ia ") || padded.contains(" eres bot ")
                || padded.contains(" robot ") || padded.contains(" garantia ") || padded.contains(" armado ");
    }

    public static String normalize(String input) {
        if (input == null) return "";
        String n = Normalizer.normalize(input, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ").replaceAll("\\s+", " ").trim();
    }
}

