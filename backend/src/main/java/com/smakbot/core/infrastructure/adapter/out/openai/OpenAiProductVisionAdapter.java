package com.smakbot.core.infrastructure.adapter.out.openai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.domain.ports.out.ProductVisionPort;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Adaptador de visión multimodal basado en OpenAI GPT-4o-mini.
 * Extrae SKU (ej. EZRY123), producto y precio de banners publicitarios y fotografías enviadas por clientes.
 */
@Component
public class OpenAiProductVisionAdapter implements ProductVisionPort {

    private static final Logger log = LoggerFactory.getLogger(OpenAiProductVisionAdapter.class);
    private static final String DEFAULT_TENANT_TAG = "unknown";

    private final String openAiApiKey;
    private final String openAiModel;
    private final String openAiBaseUrl;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    private final MeterRegistry meterRegistry;

    public OpenAiProductVisionAdapter(
            String openAiApiKey,
            String openAiModel,
            String openAiBaseUrl,
            ObjectMapper objectMapper) {
        this(openAiApiKey, openAiModel, openAiBaseUrl, objectMapper, (MeterRegistry) null);
    }

    @Autowired
    public OpenAiProductVisionAdapter(
            @Value("${smakbot.openai.api-key:}") String openAiApiKey,
            @Value("${smakbot.openai.model:gpt-4o-mini}") String openAiModel,
            @Value("${smakbot.openai.base-url:https://api.openai.com/v1}") String openAiBaseUrl,
            ObjectMapper objectMapper,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this(
                openAiApiKey,
                openAiModel,
                openAiBaseUrl,
                objectMapper,
                meterRegistryProvider != null ? meterRegistryProvider.getIfAvailable() : null
        );
    }

    public OpenAiProductVisionAdapter(
            String openAiApiKey,
            String openAiModel,
            String openAiBaseUrl,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry) {
        this.openAiApiKey = openAiApiKey != null ? openAiApiKey.trim() : "";
        this.openAiModel = (openAiModel != null && !openAiModel.isBlank()) ? openAiModel.trim() : "gpt-4o-mini";
        this.openAiBaseUrl = (openAiBaseUrl != null && !openAiBaseUrl.isBlank()) ? openAiBaseUrl.trim() : "https://api.openai.com/v1";
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(8000);
        requestFactory.setReadTimeout(25000);
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    public boolean isConfigured() {
        return !openAiApiKey.isBlank() && !openAiApiKey.startsWith("CHANGE_ME");
    }

    @Override
    public ProductVisionResult analyzeImage(String tenantId, byte[] imageBytes, String mimeType, String caption) {
        String safeTenant = (tenantId != null && !tenantId.isBlank()) ? tenantId.trim() : DEFAULT_TENANT_TAG;
        if (imageBytes == null || imageBytes.length == 0) {
            log.warn("Bytes de imagen vacíos en análisis visual de producto para tenant [{}].", safeTenant);
            return new ProductVisionResult(null, null, null, caption);
        }

        if (!isConfigured()) {
            log.warn("OPENAI_API_KEY no configurada; omitiendo análisis visual multimodal para tenant [{}].", safeTenant);
            return new ProductVisionResult(null, null, null, caption);
        }

        long startNanos = System.nanoTime();
        long promptTokens = 0;
        long completionTokens = 0;
        long totalTokens = 0;

        try {
            String effectiveMime = (mimeType != null && !mimeType.isBlank()) ? mimeType : "image/jpeg";
            String base64Image = Base64.getEncoder().encodeToString(imageBytes);
            String dataUrl = "data:" + effectiveMime + ";base64," + base64Image;

            String systemPrompt = """
                    Eres un asistente de visión comercial para una tienda de muebles en Honduras (SMAK).
                    Tu función es clasificar y analizar la imagen que el cliente envió por WhatsApp.
                    Debes extraer con máxima precisión en JSON:
                    1. "imageType": Clasifica la imagen en uno de estos valores exactos:
                       - "PRODUCT": foto, banner o anuncio donde se muestra un mueble o artículo en venta.
                       - "PAYMENT_RECEIPT": comprobante de transferencia bancaria o depósito.
                       - "CHAT_SCREENSHOT": captura de pantalla de una conversación de WhatsApp/chat/texto sin producto destacado.
                       - "OTHER": cualquier otra imagen que no sea producto ni comprobante.
                    2. "sku": Código alfanumérico visible de referencia o SKU (por ejemplo: EZRY123, SKM-956, ZGS-534, ART0001). Si no hay SKU visible o no es "PRODUCT", pon null.
                    3. "productName": Nombre o tipo del producto principal visible si imageType es "PRODUCT" (ej. "Silla Gamer", "Silla de Oficina", "Escritorio"). Si es captura de chat o comprobante, pon null.
                    4. "detectedPrice": Precio numérico en Lempiras visible si existe, o null.
                    5. "summary": Resumen breve de 1 línea de lo observado en la imagen.
                    
                    Responde ÚNICAMENTE en JSON con estos campos exactos.
                    """;

            String userTextPrompt = "Por favor identifica el producto, SKU y precio de esta imagen. "
                    + (caption != null && !caption.isBlank() ? "El cliente escribió junto a la foto: \"" + caption + "\"." : "");

            List<Map<String, Object>> userContent = List.of(
                    Map.of("type", "text", "text", userTextPrompt),
                    Map.of("type", "image_url", "image_url", Map.of("url", dataUrl, "detail", "high"))
            );

            Map<String, Object> requestBody = new LinkedHashMap<>();
            requestBody.put("model", openAiModel);
            requestBody.put("temperature", 0.1);
            requestBody.put("max_tokens", 350);
            requestBody.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt),
                    Map.of("role", "user", "content", userContent)
            ));
            requestBody.put("response_format", Map.of("type", "json_object"));

            JsonNode responseNode = restClient.post()
                    .uri(openAiBaseUrl + "/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + openAiApiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(requestBody)
                    .retrieve()
                    .body(JsonNode.class);

            if (responseNode != null && responseNode.has("usage")) {
                JsonNode usage = responseNode.get("usage");
                promptTokens = usage.path("prompt_tokens").asLong(0);
                completionTokens = usage.path("completion_tokens").asLong(0);
                totalTokens = usage.path("total_tokens").asLong(0);
            }

            if (responseNode != null && responseNode.has("choices") && !responseNode.get("choices").isEmpty()) {
                String contentJson = responseNode.get("choices").get(0).path("message").path("content").asText("");
                if (!contentJson.isBlank()) {
                    JsonNode parsed = objectMapper.readTree(contentJson);
                    String sku = parsed.hasNonNull("sku") ? parsed.get("sku").asText().trim() : null;
                    String productName = parsed.hasNonNull("productName") ? parsed.get("productName").asText().trim() : null;
                    Double detectedPrice = parsed.hasNonNull("detectedPrice") ? parsed.get("detectedPrice").asDouble() : null;
                    String summary = parsed.hasNonNull("summary") ? parsed.get("summary").asText().trim() : caption;

                    // Limpieza de SKU (remover comillas o espacios extras)
                    if (sku != null) {
                        sku = sku.replaceAll("[\"']", "").trim();
                        if (sku.equalsIgnoreCase("null") || sku.isBlank()) {
                            sku = null;
                        }
                    }

                    String rawType = parsed.hasNonNull("imageType") ? parsed.get("imageType").asText("").trim().toUpperCase() : "";
                    ImageType imageType;
                    try {
                        imageType = !rawType.isBlank() ? ImageType.valueOf(rawType) : null;
                    } catch (IllegalArgumentException ignored) {
                        imageType = null;
                    }
                    if (imageType == null) {
                        if (sku != null || (productName != null && !productName.isBlank())) {
                            imageType = ImageType.PRODUCT;
                        } else if (summary != null && summary.toLowerCase().matches(".*(whatsapp|conversaci[oó]n|captura|chat).*")) {
                            imageType = ImageType.CHAT_SCREENSHOT;
                        } else {
                            imageType = ImageType.OTHER;
                        }
                    }

                    long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
                    recordVisionTelemetry(safeTenant, promptTokens, completionTokens, totalTokens, latencyMs);

                    log.info("Visión GPT completada [tenant={}] -> Tipo: [{}], SKU: [{}], Producto: [{}], Precio: [{}], Resumen: [{}]",
                            safeTenant, imageType, sku, productName, detectedPrice, summary);

                    return new ProductVisionResult(sku, productName, detectedPrice, summary, imageType);
                }
            }

            long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            recordVisionErrorMetric(safeTenant);
            recordVisionTelemetry(safeTenant, promptTokens, completionTokens, totalTokens, latencyMs);
            log.warn("Respuesta vacía o inesperada de OpenAI Vision para imagen [tenant={}].", safeTenant);
        } catch (Exception ex) {
            long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            recordVisionErrorMetric(safeTenant);
            recordVisionTelemetry(safeTenant, promptTokens, completionTokens, totalTokens, latencyMs);
            log.error("Error al procesar análisis visual con OpenAI ({}) [tenant={}]: {}", openAiModel, safeTenant, ex.getMessage(), ex);
        }

        return new ProductVisionResult(null, null, null, caption);
    }

    private void recordVisionTelemetry(String tenantId, long promptTokens, long completionTokens, long totalTokens, long latencyMs) {
        log.info("openai_vision tenantId={} sessionId=vision model={} toolCallsCount=0 promptTokens={} completionTokens={} totalTokens={} latencyMs={}",
                tenantId, openAiModel, promptTokens, completionTokens, totalTokens, latencyMs);

        if (meterRegistry != null) {
            meterRegistry.timer("smakbot.ai.latency", "tenantId", tenantId, "model", openAiModel, "operation", "vision")
                    .record(latencyMs, TimeUnit.MILLISECONDS);
            if (promptTokens > 0) {
                meterRegistry.counter("smakbot.ai.tokens", "tenantId", tenantId, "model", openAiModel, "type", "prompt")
                        .increment(promptTokens);
            }
            if (completionTokens > 0) {
                meterRegistry.counter("smakbot.ai.tokens", "tenantId", tenantId, "model", openAiModel, "type", "completion")
                        .increment(completionTokens);
            }
            if (totalTokens > 0) {
                meterRegistry.counter("smakbot.ai.tokens", "tenantId", tenantId, "model", openAiModel, "type", "total")
                        .increment(totalTokens);
            }
        }
    }

    private void recordVisionErrorMetric(String tenantId) {
        if (meterRegistry != null) {
            meterRegistry.counter("smakbot.ai.errors", "tenantId", tenantId, "model", openAiModel, "operation", "vision")
                    .increment();
        }
    }
}

