package com.smakbot.core.infrastructure.adapter.in.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.domain.model.WhatsAppConfig;
import com.smakbot.core.domain.ports.out.NotificationSenderPort;
import com.smakbot.core.domain.ports.out.ProductVisionPort;
import com.smakbot.core.infrastructure.adapter.in.web.dto.WhatsAppWebhookPayload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * Coordinador distribuido por remitente para evitar condiciones de carrera entre webhooks concurrentes
 * de Meta WhatsApp Cloud API y consolidar ráfagas rápidas (ej. "Hola" + "tienen la silla gamer" + "cuanto vale")
 * en un solo turno conversacional coherente.
 *
 * Respaldado por Redis (lista + ventana deslizante + lock distribuido + drenaje atómico Lua)
 * con fallback automático a coordinación en memoria local si Redis no está disponible.
 */
@Component
public class WhatsAppSenderBatchCoordinator {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppSenderBatchCoordinator.class);

    static final long DEFAULT_DEBOUNCE_MS = 2500L;
    static final long DEFAULT_MAX_WAIT_MS = 8000L;
    private static final Duration QUEUE_SAFETY_TTL = Duration.ofSeconds(60);
    private static final Duration LOCK_TTL = Duration.ofSeconds(30);

    static final String QUEUE_KEY_PREFIX = "smakbot:wa:batch:queue:";
    static final String WINDOW_KEY_PREFIX = "smakbot:wa:batch:window:";
    static final String FIRST_KEY_PREFIX = "smakbot:wa:batch:first:";
    static final String LOCK_KEY_PREFIX = "smakbot:wa:batch:lock:";

    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> DRAIN_QUEUE_SCRIPT = createDrainScript();
    private static final DefaultRedisScript<Long> RELEASE_LOCK_SCRIPT = createReleaseLockScript();

    private static final ConcurrentHashMap<String, SenderState> SENDERS = new ConcurrentHashMap<>();
    private static volatile WhatsAppSenderBatchCoordinator activeInstance;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final boolean redisEnabled;
    private final long batchWindowMs;
    private final long maxWaitMs;

    @Autowired
    public WhatsAppSenderBatchCoordinator(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            @Value("${smakbot.redis.enabled:true}") boolean redisEnabled,
            @Value("${smakbot.whatsapp.batch-window-ms:2500}") long batchWindowMs,
            @Value("${smakbot.whatsapp.batch-max-wait-ms:8000}") long maxWaitMs) {
        this(
                redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null,
                objectMapperProvider != null && objectMapperProvider.getIfAvailable() != null
                        ? objectMapperProvider.getIfAvailable()
                        : new ObjectMapper(),
                redisEnabled,
                batchWindowMs,
                maxWaitMs
        );
        activeInstance = this;
    }

    public WhatsAppSenderBatchCoordinator(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            boolean redisEnabled,
            long batchWindowMs,
            long maxWaitMs) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.redisEnabled = redisEnabled;
        this.batchWindowMs = batchWindowMs > 0 ? batchWindowMs : DEFAULT_DEBOUNCE_MS;
        this.maxWaitMs = maxWaitMs > 0 ? maxWaitMs : DEFAULT_MAX_WAIT_MS;
    }

    /**
     * Encola los mensajes del remitente y ejecuta el procesamiento consolidado bajo debounce distribuido en Redis
     * (con fallback automático en memoria local si Redis falla o está deshabilitado).
     */
    public void submit(
            String senderKey,
            List<WhatsAppWebhookPayload.Message> messages,
            Consumer<List<WhatsAppWebhookPayload.Message>> batchHandler) {
        submit(senderKey, messages, this.batchWindowMs, this.maxWaitMs, batchHandler);
    }

    public void submit(
            String senderKey,
            List<WhatsAppWebhookPayload.Message> messages,
            long debounceMs,
            long maxWaitWindowMs,
            Consumer<List<WhatsAppWebhookPayload.Message>> batchHandler) {
        if (messages == null || messages.isEmpty() || batchHandler == null) {
            return;
        }
        String key = (senderKey == null || senderKey.isBlank()) ? "default" : senderKey.trim();

        if (redisEnabled && redisTemplate != null) {
            try {
                submitDistributedRedis(key, messages, debounceMs, maxWaitWindowMs, batchHandler);
                return;
            } catch (DataAccessException ex) {
                log.warn("Redis no disponible para debounce distribuido de WhatsApp [{}]. Degradando a memoria local: {}",
                        key, ex.getMessage());
            } catch (Exception ex) {
                log.warn("Error inesperado en debounce distribuido Redis [{}]. Degradando a memoria local: {}",
                        key, ex.getMessage());
            }
        }

        submitInMemory(key, messages, debounceMs, maxWaitWindowMs, batchHandler);
    }

    private void submitDistributedRedis(
            String senderKey,
            List<WhatsAppWebhookPayload.Message> messages,
            long debounceMs,
            long maxWaitWindowMs,
            Consumer<List<WhatsAppWebhookPayload.Message>> batchHandler) throws Exception {

        String queueKey = QUEUE_KEY_PREFIX + senderKey;
        String windowKey = WINDOW_KEY_PREFIX + senderKey;
        String firstKey = FIRST_KEY_PREFIX + senderKey;
        String lockKey = LOCK_KEY_PREFIX + senderKey;

        // 1. Encolar mensajes serializados en la lista Redis con TTL de seguridad de 60s
        for (WhatsAppWebhookPayload.Message msg : messages) {
            if (msg != null) {
                String json = objectMapper.writeValueAsString(msg);
                redisTemplate.opsForList().rightPush(queueKey, json);
            }
        }
        redisTemplate.expire(queueKey, QUEUE_SAFETY_TTL);

        // 2. Registrar ventana deslizante con batchToken único y tope máximo global (8s por defecto)
        long enqueuedAt = System.currentTimeMillis();
        String myToken = UUID.randomUUID().toString();
        Duration windowTtl = Duration.ofMillis(Math.max(debounceMs * 2L, 5000L));
        redisTemplate.opsForValue().set(windowKey, myToken, windowTtl);

        redisTemplate.opsForValue().setIfAbsent(firstKey, String.valueOf(enqueuedAt), QUEUE_SAFETY_TTL);
        long firstSeenMs = parseLongOrDefault(redisTemplate.opsForValue().get(firstKey), enqueuedAt);

        // 3. Esperar la ventana de debounce deslizante (cediendo si llega un mensaje más reciente)
        long effectiveDeadline = Math.min(enqueuedAt + debounceMs, firstSeenMs + maxWaitWindowMs);
        while (debounceMs > 0) {
            long now = System.currentTimeMillis();
            long remaining = effectiveDeadline - now;
            if (remaining <= 0) {
                break;
            }
            try {
                Thread.sleep(Math.min(remaining, 80L));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
            String activeToken = redisTemplate.opsForValue().get(windowKey);
            if (activeToken != null && !myToken.equals(activeToken)
                    && System.currentTimeMillis() < (firstSeenMs + maxWaitWindowMs)) {
                log.debug("Ventana de debounce extendida por mensaje más reciente para [{}]; cediendo liderazgo.", senderKey);
                return;
            }
        }

        // Verificación final antes de competir por el lock
        String activeToken = redisTemplate.opsForValue().get(windowKey);
        if (activeToken != null && !myToken.equals(activeToken)
                && System.currentTimeMillis() < (firstSeenMs + maxWaitWindowMs)) {
            return;
        }

        // 4. Elección de líder distribuido mediante lock en Redis (TTL 30s)
        String lockOwner = UUID.randomUUID().toString();
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(lockKey, lockOwner, LOCK_TTL);
        if (!Boolean.TRUE.equals(acquired)) {
            log.debug("Otra instancia/hilo ya procesa el lote para [{}].", senderKey);
            return;
        }

        try {
            // 5. Drenaje atómico (Lua LRANGE + DEL) con ciclo de re-drenaje para mensajes tardíos
            while (true) {
                List<String> rawBatch = drainQueueAtomically(queueKey, firstKey);
                if (rawBatch.isEmpty()) {
                    break;
                }
                List<WhatsAppWebhookPayload.Message> deserialized = new ArrayList<>(rawBatch.size());
                for (String rawJson : rawBatch) {
                    if (rawJson != null && !rawJson.isBlank()) {
                        deserialized.add(objectMapper.readValue(rawJson, WhatsAppWebhookPayload.Message.class));
                    }
                }
                if (!deserialized.isEmpty()) {
                    batchHandler.accept(deserialized);
                }

                // Verificar si llegaron mensajes tardíos durante el procesamiento del turno
                Long remainingSize = redisTemplate.opsForList().size(queueKey);
                if (remainingSize == null || remainingSize <= 0L) {
                    break;
                }
                log.debug("Detectados {} mensaje(s) tardío(s) para [{}] tras procesar turno; ejecutando drenaje adicional.",
                        remainingSize, senderKey);
            }
        } finally {
            releaseLockSafely(lockKey, lockOwner);
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> drainQueueAtomically(String queueKey, String firstKey) {
        List<?> result = redisTemplate.execute(DRAIN_QUEUE_SCRIPT, List.of(queueKey, firstKey));
        if (result == null || result.isEmpty()) {
            return List.of();
        }
        List<String> items = new ArrayList<>(result.size());
        for (Object item : result) {
            if (item != null) {
                items.add(item.toString());
            }
        }
        return items;
    }

    private void releaseLockSafely(String lockKey, String lockOwner) {
        try {
            redisTemplate.execute(RELEASE_LOCK_SCRIPT, List.of(lockKey), lockOwner);
        } catch (Exception ex) {
            log.warn("Error liberando lock Redis [{}]: {}", lockKey, ex.getMessage());
        }
    }

    private long parseLongOrDefault(String value, long fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    // =========================================================================
    // FACHADA ESTÁTICA RETROCOMPATIBLE + FALLBACK EN MEMORIA LOCAL
    // =========================================================================
    public static void submitAndRun(
            String senderKey,
            List<WhatsAppWebhookPayload.Message> messages,
            Consumer<List<WhatsAppWebhookPayload.Message>> batchHandler
    ) {
        WhatsAppSenderBatchCoordinator instance = activeInstance;
        if (instance != null) {
            instance.submit(senderKey, messages, batchHandler);
            return;
        }
        submitInMemory(senderKey, messages, DEFAULT_DEBOUNCE_MS, DEFAULT_MAX_WAIT_MS, batchHandler);
    }

    static void submitAndRun(
            String senderKey,
            List<WhatsAppWebhookPayload.Message> messages,
            long debounceMs,
            long maxWaitMs,
            Consumer<List<WhatsAppWebhookPayload.Message>> batchHandler
    ) {
        submitInMemory(senderKey, messages, debounceMs, maxWaitMs, batchHandler);
    }

    static void submitInMemory(
            String senderKey,
            List<WhatsAppWebhookPayload.Message> messages,
            long debounceMs,
            long maxWaitMs,
            Consumer<List<WhatsAppWebhookPayload.Message>> batchHandler
    ) {
        if (messages == null || messages.isEmpty() || batchHandler == null) {
            return;
        }
        String key = (senderKey == null || senderKey.isBlank()) ? "default" : senderKey;
        SenderState state = SENDERS.computeIfAbsent(key, k -> new SenderState());

        boolean isCollector;
        synchronized (state) {
            for (WhatsAppWebhookPayload.Message msg : messages) {
                if (msg != null) {
                    state.queue.add(msg);
                }
            }
            state.lastEnqueuedAtMs = System.currentTimeMillis();
            isCollector = state.collectorActive.compareAndSet(false, true);
        }

        if (!isCollector) {
            log.debug("Mensaje encolado en ráfaga activa (memoria local) para remitente [{}].", key);
            return;
        }

        long firstSeen = System.currentTimeMillis();
        while (debounceMs > 0) {
            long now = System.currentTimeMillis();
            long remainingQuiet = (state.lastEnqueuedAtMs + debounceMs) - now;
            long remainingMax = (firstSeen + maxWaitMs) - now;
            long waitMs = Math.min(remainingQuiet, remainingMax);
            if (waitMs <= 0) {
                break;
            }
            try {
                Thread.sleep(Math.min(waitMs, 100L));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        state.processLock.lock();
        try {
            while (true) {
                List<WhatsAppWebhookPayload.Message> batch;
                synchronized (state) {
                    batch = new ArrayList<>(state.queue);
                    state.queue.clear();
                    if (batch.isEmpty()) {
                        state.collectorActive.set(false);
                        break;
                    }
                }
                batchHandler.accept(batch);
                synchronized (state) {
                    if (state.queue.isEmpty()) {
                        state.collectorActive.set(false);
                        break;
                    }
                }
            }
        } finally {
            state.processLock.unlock();
        }
    }

    /**
     * Consolida una ráfaga de mensajes del mismo remitente:
     * - Si es un único mensaje no-imagen, lo despacha sin alteración.
     * - Si contiene imágenes + texto (ej. screenshot de chat + "Eres una ia"), filtra imágenes
     *   no comerciales y unifica en un solo mensaje de texto para responder en 1 sola burbuja.
     */
    public static void dispatchBatch(
            WhatsAppConfig config,
            WhatsAppWebhookPayload.Value val,
            List<WhatsAppWebhookPayload.Message> batch,
            NotificationSenderPort notificationSenderPort,
            ProductVisionPort productVisionPort,
            Consumer<WhatsAppWebhookPayload.Message> singleMessageProcessor
    ) {
        if (batch == null || batch.isEmpty()) {
            return;
        }
        if (batch.size() == 1 && !"image".equalsIgnoreCase(batch.get(0).getType())) {
            singleMessageProcessor.accept(batch.get(0));
            return;
        }

        List<String> textParts = new ArrayList<>();
        List<WhatsAppWebhookPayload.Message> extraNonTextMessages = new ArrayList<>();
        ProductVisionPort.ImageType nonProductImageType = null;
        boolean sawUnreadableImage = false;
        WhatsAppWebhookPayload.Message anchorMsg = batch.get(0);

        for (WhatsAppWebhookPayload.Message msg : batch) {
            if (msg == null) {
                continue;
            }
            String type = msg.getType() != null ? msg.getType().toLowerCase() : "";
            switch (type) {
                case "text" -> {
                    if (msg.getText() != null && msg.getText().getBody() != null && !msg.getText().getBody().isBlank()) {
                        textParts.add(msg.getText().getBody().trim());
                    }
                }
                case "image" -> {
                    if (msg.getImage() == null) {
                        continue;
                    }
                    String mediaId = msg.getImage().getId();
                    String mimeType = msg.getImage().getMimeType() != null ? msg.getImage().getMimeType() : "image/jpeg";
                    String caption = msg.getImage().getCaption();
                    byte[] bytes = notificationSenderPort.downloadMedia(config, mediaId);
                    if (bytes != null && bytes.length > 0) {
                        ProductVisionPort.ProductVisionResult vision = productVisionPort.analyzeImage(
                                config.tenantId(), bytes, mimeType, caption);
                        if (vision != null && vision.hasSku()) {
                            String prompt = "Quiero el producto con SKU " + vision.sku()
                                    + (vision.productName() != null ? " (" + vision.productName() + ")" : "")
                                    + (caption != null && !caption.isBlank() ? ". Mensaje del cliente: " + caption : "");
                            textParts.add(prompt);
                        } else if (vision != null && vision.hasProduct() && !vision.isNonProductImage()) {
                            String prompt = "Quiero comprar " + vision.productName()
                                    + (vision.detectedPrice() != null ? " de L." + vision.detectedPrice() : "")
                                    + (caption != null && !caption.isBlank() ? ". Mensaje del cliente: " + caption : "");
                            textParts.add(prompt);
                        } else if (vision != null && vision.isNonProductImage()) {
                            nonProductImageType = vision.imageType();
                            if (caption != null && !caption.isBlank()) {
                                textParts.add(caption.trim());
                            } else {
                                log.info("Imagen no comercial detectada ({}) en ráfaga del cliente {}; omitiendo pitch de producto.",
                                        vision.imageType(), anchorMsg.getFrom());
                            }
                        } else if (caption != null && !caption.isBlank()) {
                            textParts.add(caption.trim());
                        } else {
                            sawUnreadableImage = true;
                        }
                    } else if (caption != null && !caption.isBlank()) {
                        textParts.add(caption.trim());
                    } else {
                        sawUnreadableImage = true;
                    }
                }
                default -> {
                    if (batch.size() == 1) {
                        singleMessageProcessor.accept(msg);
                        return;
                    }
                    extraNonTextMessages.add(msg);
                }
            }
        }

        if (!textParts.isEmpty()) {
            WhatsAppWebhookPayload.Message mergedTextMsg = new WhatsAppWebhookPayload.Message();
            mergedTextMsg.setFrom(anchorMsg.getFrom());
            mergedTextMsg.setId(anchorMsg.getId());
            mergedTextMsg.setTimestamp(anchorMsg.getTimestamp());
            mergedTextMsg.setType("text");
            WhatsAppWebhookPayload.Text textObj = new WhatsAppWebhookPayload.Text();
            textObj.setBody(String.join("\n", textParts));
            mergedTextMsg.setText(textObj);
            singleMessageProcessor.accept(mergedTextMsg);
        } else if (nonProductImageType != null && extraNonTextMessages.isEmpty()) {
            String reply = nonProductImageMessage(nonProductImageType);
            notificationSenderPort.sendText(config, anchorMsg.getFrom(), reply);
        } else if (sawUnreadableImage && extraNonTextMessages.isEmpty()) {
            notificationSenderPort.sendText(
                    config,
                    anchorMsg.getFrom(),
                    "Recibí tu imagen, pero no pude identificar qué mueble buscas. ¿Me compartes el nombre del modelo o una foto más clara del producto?"
            );
        }

        for (WhatsAppWebhookPayload.Message extra : extraNonTextMessages) {
            singleMessageProcessor.accept(extra);
        }
    }

    static String nonProductImageMessage(ProductVisionPort.ImageType imageType) {
        if (imageType == ProductVisionPort.ImageType.PAYMENT_RECEIPT) {
            return "Recibí tu imagen. En SMAK el pago es contra entrega al recibir tu pedido con Cargo Expreso, por lo que no necesitas enviar comprobante previo. ¿En qué más te puedo ayudar?";
        }
        if (imageType == ProductVisionPort.ImageType.CHAT_SCREENSHOT) {
            return "Recibí tu captura, pero no logro identificar un mueble específico en la imagen. ¿Me compartes el nombre del producto o en qué te puedo ayudar?";
        }
        return "Recibí tu imagen, pero no logro identificar qué mueble de nuestro catálogo buscas. ¿Me indicas el modelo o en qué te puedo ayudar?";
    }

    @SuppressWarnings("rawtypes")
    private static DefaultRedisScript<List> createDrainScript() {
        DefaultRedisScript<List> script = new DefaultRedisScript<>();
        script.setScriptText("""
                local items = redis.call('LRANGE', KEYS[1], 0, -1)
                if #items > 0 then
                    redis.call('DEL', KEYS[1])
                end
                if KEYS[2] then
                    redis.call('DEL', KEYS[2])
                end
                return items
                """);
        script.setResultType(List.class);
        return script;
    }

    private static DefaultRedisScript<Long> createReleaseLockScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setScriptText("""
                if redis.call('GET', KEYS[1]) == ARGV[1] then
                    return redis.call('DEL', KEYS[1])
                end
                return 0
                """);
        script.setResultType(Long.class);
        return script;
    }

    private static final class SenderState {
        final ReentrantLock processLock = new ReentrantLock(true);
        final List<WhatsAppWebhookPayload.Message> queue = new ArrayList<>();
        final AtomicBoolean collectorActive = new AtomicBoolean(false);
        volatile long lastEnqueuedAtMs = 0L;
    }
}
