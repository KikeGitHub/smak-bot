package com.smakbot.core.application.engine;

import com.smakbot.core.domain.model.GeoLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resuelve URLs cortas y enlaces directos de Google Maps a coordenadas GPS y
 * direcciones normalizadas en Honduras aptas para paquetería (Cargo Expreso).
 */
public final class GoogleMapsUrlResolver {

    private static final Logger log = LoggerFactory.getLogger(GoogleMapsUrlResolver.class);

    private static final Pattern MAPS_URL_PATTERN = Pattern.compile(
            "https?://(?:maps\\.app\\.goo\\.gl/[A-Za-z0-9_-]+|goo\\.gl/maps/[A-Za-z0-9_-]+|(?:www\\.)?google\\.[a-z.]+/maps/[^\\s\"'<>]+|maps\\.google\\.[a-z.]+/[^\\s\"'<>]+)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern AT_COORDS = Pattern.compile("@(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)");
    private static final Pattern BANG_COORDS = Pattern.compile("!3d(-?\\d+\\.\\d+)!4d(-?\\d+\\.\\d+)");
    private static final Pattern QUERY_COORDS = Pattern.compile("[?&](?:q|query|ll|daddr)=(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)");
    private static final Pattern PLACE_NAME = Pattern.compile("/place/([^/@]+)/");

    private record KnownCity(String name, double lat, double lng) {}

    private static final List<KnownCity> HN_CITIES = List.of(
            new KnownCity("Puerto Cortés", 15.8256, -87.9297),
            new KnownCity("San Pedro Sula", 15.5042, -88.0250),
            new KnownCity("Tegucigalpa", 14.0723, -87.1921),
            new KnownCity("La Ceiba", 15.7597, -86.7822),
            new KnownCity("Choluteca", 13.3003, -87.1908),
            new KnownCity("Comayagua", 14.4514, -87.6375),
            new KnownCity("El Progreso", 15.4000, -87.8000),
            new KnownCity("Danlí", 14.0333, -86.5833),
            new KnownCity("Roatán", 16.3282, -86.5327),
            new KnownCity("Siguatepeque", 14.5978, -87.8344),
            new KnownCity("Santa Rosa de Copán", 14.7667, -88.7792),
            new KnownCity("Villanueva", 15.3167, -87.9833),
            new KnownCity("Choloma", 15.6144, -87.9531),
            new KnownCity("La Lima", 15.4333, -87.9167)
    );

    private GoogleMapsUrlResolver() {}

    public static boolean containsGoogleMapsUrl(String text) {
        if (text == null || text.isBlank()) return false;
        return MAPS_URL_PATTERN.matcher(text).find();
    }

    public static Optional<String> extractUrl(String text) {
        if (text == null || text.isBlank()) return Optional.empty();
        Matcher m = MAPS_URL_PATTERN.matcher(text);
        if (m.find()) {
            return Optional.of(m.group());
        }
        return Optional.empty();
    }

    public static Optional<GeoLocation> resolve(String textOrUrl) {
        if (textOrUrl == null || textOrUrl.isBlank()) return Optional.empty();
        String initialUrl = extractUrl(textOrUrl).orElse(textOrUrl.trim());
        if (!initialUrl.startsWith("http://") && !initialUrl.startsWith("https://")) {
            return Optional.empty();
        }

        try {
            ParsedCoordinates coords = extractCoordinates(initialUrl);
            String finalUrl = initialUrl;
            if (coords == null) {
                // Solo si la URL inicial no tiene coordenadas directas (ej. maps.app.goo.gl), seguir redirecciones
                finalUrl = followRedirects(initialUrl);
                coords = extractCoordinates(finalUrl);
            }

            if (coords == null) {
                log.warn("No se pudieron extraer coordenadas GPS de Google Maps URL: {}", finalUrl);
                return Optional.empty();
            }

            String placeName = extractPlaceName(finalUrl).orElse(extractPlaceName(initialUrl).orElse(null));
            String resolvedAddress = reverseGeocode(coords.lat, coords.lng, placeName);

            return Optional.of(new GeoLocation(coords.lat, coords.lng, resolvedAddress, finalUrl));
        } catch (Exception e) {
            log.warn("Error resolviendo enlace Google Maps '{}': {}", textOrUrl, e.getMessage());
            return Optional.empty();
        }
    }

    private static String followRedirects(String startUrl) {
        String currentUrl = startUrl;
        for (int i = 0; i < 5; i++) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URI(currentUrl).toURL().openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
                conn.setConnectTimeout(2500);
                conn.setReadTimeout(2500);

                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String location = conn.getHeaderField("Location");
                    if (location != null && !location.isBlank()) {
                        if (!location.startsWith("http")) {
                            URI base = new URI(currentUrl);
                            currentUrl = base.resolve(location).toString();
                        } else {
                            currentUrl = location;
                        }
                        continue;
                    }
                }
                break;
            } catch (Exception e) {
                log.debug("Excepción siguiendo redirección desde {}: {}", currentUrl, e.getMessage());
                break;
            } finally {
                if (conn != null) {
                    try { conn.disconnect(); } catch (Exception ignored) {}
                }
            }
        }
        return currentUrl;
    }

    private record ParsedCoordinates(double lat, double lng) {}

    private static ParsedCoordinates extractCoordinates(String url) {
        if (url == null || url.isBlank()) return null;

        Matcher at = AT_COORDS.matcher(url);
        if (at.find()) {
            return parseDoubles(at.group(1), at.group(2));
        }

        Matcher bang = BANG_COORDS.matcher(url);
        if (bang.find()) {
            return parseDoubles(bang.group(1), bang.group(2));
        }

        Matcher query = QUERY_COORDS.matcher(url);
        if (query.find()) {
            return parseDoubles(query.group(1), query.group(2));
        }

        return null;
    }

    private static ParsedCoordinates parseDoubles(String latStr, String lngStr) {
        try {
            double lat = Double.parseDouble(latStr);
            double lng = Double.parseDouble(lngStr);
            return new ParsedCoordinates(lat, lng);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Optional<String> extractPlaceName(String url) {
        if (url == null) return Optional.empty();
        Matcher m = PLACE_NAME.matcher(url);
        if (m.find()) {
            try {
                String rawName = m.group(1);
                String decoded = URLDecoder.decode(rawName, StandardCharsets.UTF_8).replace('+', ' ').trim();
                // Descartar si son coordenadas o datos técnicos
                if (!decoded.isBlank() && !decoded.contains("!1s") && !decoded.matches("^-?\\d.*") && decoded.length() >= 3) {
                    return Optional.of(decoded);
                }
            } catch (Exception ignored) {}
        }
        return Optional.empty();
    }

    private static String reverseGeocode(double lat, double lng, String placeName) {
        String osmAddress = queryNominatim(lat, lng);
        if (osmAddress != null && !osmAddress.isBlank()) {
            if (placeName != null && !placeName.isBlank() && !osmAddress.toLowerCase(Locale.ROOT).contains(placeName.toLowerCase(Locale.ROOT))) {
                return placeName + ", " + osmAddress;
            }
            return osmAddress;
        }

        // Fallback geográfico determinista por cercanía a cabeceras municipales de Honduras
        String closestCity = findClosestHondurasCity(lat, lng);
        String prefix = (placeName != null && !placeName.isBlank()) ? (placeName + ", ") : "";
        return String.format(Locale.US, "%s%s, Honduras (GPS: %.5f, %.5f)", prefix, closestCity, lat, lng);
    }

    private static String queryNominatim(double lat, double lng) {
        HttpURLConnection conn = null;
        try {
            String uriStr = String.format(Locale.US,
                    "https://nominatim.openstreetmap.org/reverse?format=json&lat=%.6f&lon=%.6f&zoom=18&addressdetails=1",
                    lat, lng);
            conn = (HttpURLConnection) new URI(uriStr).toURL().openConnection();
            conn.setRequestProperty("User-Agent", "SmakBot-Delivery/1.0 (delivery@smakbot.com)");
            conn.setConnectTimeout(2000);
            conn.setReadTimeout(2000);

            if (conn.getResponseCode() == 200) {
                byte[] bytes = conn.getInputStream().readAllBytes();
                String body = new String(bytes, StandardCharsets.UTF_8);
                // Extraer "display_name"
                Pattern p = Pattern.compile("\"display_name\"\\s*:\\s*\"([^\"]+)\"");
                Matcher m = p.matcher(body);
                if (m.find()) {
                    String rawDisplay = m.group(1);
                    return rawDisplay.replace("\\/", "/").trim();
                }
            }
        } catch (Exception e) {
            log.debug("Nominatim no disponible o sin conexión (fallback local aplicado): {}", e.getMessage());
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Exception ignored) {}
            }
        }
        return null;
    }

    private static String findClosestHondurasCity(double lat, double lng) {
        KnownCity best = HN_CITIES.get(0);
        double minDistance = Double.MAX_VALUE;
        for (KnownCity c : HN_CITIES) {
            double dLat = c.lat - lat;
            double dLng = c.lng - lng;
            double distSq = dLat * dLat + dLng * dLng;
            if (distSq < minDistance) {
                minDistance = distSq;
                best = c;
            }
        }
        return best.name;
    }
}
