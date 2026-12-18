package com.smakbot.core.infrastructure.adapter.in.web;

import com.smakbot.core.domain.model.WhatsAppConfig;
import com.smakbot.core.domain.ports.out.NotificationSenderPort;
import com.smakbot.core.domain.ports.out.ProductVisionPort;
import com.smakbot.core.infrastructure.adapter.in.web.dto.WhatsAppWebhookPayload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * Coordinador por remitente para evitar condiciones de carrera entre webhooks concurrentes
 * de Meta WhatsApp Cloud API y consolidar ráfagas rápidas (ej. captura + texto en 1.4s)
 * en un solo turno conversacional coherente.
 */
public final class WhatsAppSenderBatchCoordinator {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppSenderBatchCoordinator.class);

    static final long DEFAULT_DEBOUNCE_MS = 1600L;
    static final long DEFAULT_MAX_WAIT_MS = 4500L;

    private static final ConcurrentHashMap<String, SenderState> SENDERS = new ConcurrentHashMap<>();

    private WhatsAppSenderBatchCoordinator() {
    }

    public static void submitAndRun(
            String senderKey,
            List<WhatsAppWebhookPayload.Message> messages,
            Consumer<List<WhatsAppWebhookPayload.Message>> batchHandler
    ) {
        submitAndRun(senderKey, messages, DEFAULT_DEBOUNCE_MS, DEFAULT_MAX_WAIT_MS, batchHandler);
    }

    static void submitAndRun(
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
            log.debug("Mensaje encolado en ráfaga activa para remitente [{}].", key);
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
                Thread.sleep(Math.min(waitMs, 200L));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        state.processLock.lock();
        try {
            List<WhatsAppWebhookPayload.Message> batch;
            synchronized (state) {
                batch = new ArrayList<>(state.queue);
                state.queue.clear();
                state.collectorActive.set(false);
            }
            if (!batch.isEmpty()) {
                batchHandler.accept(batch);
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
                        ProductVisionPort.ProductVisionResult vision = productVisionPort.analyzeImage(bytes, mimeType, caption);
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

    private static final class SenderState {
        final ReentrantLock processLock = new ReentrantLock(true);
        final List<WhatsAppWebhookPayload.Message> queue = new ArrayList<>();
        final AtomicBoolean collectorActive = new AtomicBoolean(false);
        volatile long lastEnqueuedAtMs = 0L;
    }
}
