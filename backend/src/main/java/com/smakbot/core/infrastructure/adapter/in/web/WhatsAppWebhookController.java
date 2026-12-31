package com.smakbot.core.infrastructure.adapter.in.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.domain.model.BotReply;
import com.smakbot.core.domain.model.Channel;
import com.smakbot.core.domain.model.GeoLocation;
import com.smakbot.core.domain.model.IncomingMessage;
import com.smakbot.core.domain.model.WhatsAppConfig;
import com.smakbot.core.domain.ports.in.ProcessMessageUseCase;
import com.smakbot.core.domain.ports.out.NotificationSenderPort;
import com.smakbot.core.domain.ports.out.ProductVisionPort;
import com.smakbot.core.domain.ports.out.WhatsAppConfigRepositoryPort;
import com.smakbot.core.infrastructure.adapter.in.web.dto.WhatsAppWebhookPayload;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Async;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;

@RestController
@RequestMapping("/api/v1/whatsapp")
@Tag(name = "WhatsApp Cloud API Webhook", description = "Recepción de eventos y apretón de manos con Meta Graph API")
public class WhatsAppWebhookController {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookController.class);

    private final WhatsAppConfigRepositoryPort configRepositoryPort;
    private final ProcessMessageUseCase processMessageUseCase;
    private final NotificationSenderPort notificationSenderPort;
    private final com.smakbot.core.domain.ports.out.AudioTranscriptionPort audioTranscriptionPort;
    private final com.smakbot.core.domain.ports.out.TextToSpeechPort textToSpeechPort;
    private final ProductVisionPort productVisionPort;
    private final com.smakbot.core.infrastructure.service.redis.WhatsAppIdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;
    private final String carouselTemplateName;
    private final String carouselTemplateLang;
    private final String configuredVerifyToken;
    private final String configuredAppSecret;

    @Autowired
    public WhatsAppWebhookController(WhatsAppConfigRepositoryPort configRepositoryPort,
                                     ProcessMessageUseCase processMessageUseCase,
                                     NotificationSenderPort notificationSenderPort,
                                     com.smakbot.core.domain.ports.out.AudioTranscriptionPort audioTranscriptionPort,
                                     com.smakbot.core.domain.ports.out.TextToSpeechPort textToSpeechPort,
                                     ProductVisionPort productVisionPort,
                                     com.smakbot.core.infrastructure.service.redis.WhatsAppIdempotencyService idempotencyService,
                                     ObjectMapper objectMapper,
                                     @Value("${smakbot.meta.carousel-template-name:}") String carouselTemplateName,
                                     @Value("${smakbot.meta.carousel-template-lang:es}") String carouselTemplateLang,
                                     @Value("${smakbot.meta.verify-token:}") String configuredVerifyToken,
                                     @Value("${smakbot.meta.app-secret:}") String configuredAppSecret) {
        this.configRepositoryPort = configRepositoryPort;
        this.processMessageUseCase = processMessageUseCase;
        this.notificationSenderPort = notificationSenderPort;
        this.audioTranscriptionPort = audioTranscriptionPort;
        this.textToSpeechPort = textToSpeechPort;
        this.productVisionPort = productVisionPort;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.carouselTemplateName = carouselTemplateName != null ? carouselTemplateName.trim() : "";
        this.carouselTemplateLang = (carouselTemplateLang != null && !carouselTemplateLang.isBlank()) ? carouselTemplateLang.trim() : "es";
        this.configuredVerifyToken = configuredVerifyToken != null ? configuredVerifyToken.trim() : "";
        this.configuredAppSecret = configuredAppSecret != null ? configuredAppSecret.trim() : "";
    }

    @GetMapping("/webhook")
    @Operation(summary = "Verificación de Webhook (Meta Handshake)",
               description = "Responde a la solicitud de validación de URL de webhook de Meta devolviendo hub.challenge")
    public ResponseEntity<String> verifyWebhook(
            @RequestParam("hub.mode") String mode,
            @RequestParam("hub.verify_token") String token,
            @RequestParam("hub.challenge") String challenge) {

        log.info("Verificación de webhook recibida: mode={}", mode);

        if ("subscribe".equals(mode) && token != null && !token.isBlank()) {
            boolean validFromDb = configRepositoryPort.findByVerifyToken(token).isPresent();
            boolean validFromEnv = !configuredVerifyToken.isBlank()
                    && MessageDigest.isEqual(
                            configuredVerifyToken.getBytes(StandardCharsets.UTF_8),
                            token.getBytes(StandardCharsets.UTF_8));

            if (validFromDb || validFromEnv) {
                log.info("Webhook de Meta verificado con éxito");
                return ResponseEntity.ok(challenge);
            }
        }

        log.warn("Verificación de webhook de Meta fallida. Token inválido o no coincide.");
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Verification token mismatch");
    }

    @PostMapping("/webhook")
    @Operation(summary = "Recepción de eventos de WhatsApp",
               description = "Recibe mensajes entrantes, confirmaciones y ubicaciones GPS desde Meta Cloud API validando firma X-Hub-Signature-256")
    public ResponseEntity<String> receiveWebhook(
            @RequestBody(required = false) String rawPayload,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signatureHeader) {
        if (rawPayload == null || rawPayload.isBlank()) {
            log.warn("Webhook POST de WhatsApp rechazado: payload vacío.");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        String phoneNumberId = extractPhoneNumberId(rawPayload);
        String appSecret = resolveAppSecret(phoneNumberId);
        if (appSecret == null || appSecret.isBlank()) {
            log.warn("Webhook POST de WhatsApp rechazado: appSecret no configurado para phone_number_id [{}].", phoneNumberId);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        if (!isValidHmacSha256Signature(rawPayload, signatureHeader, appSecret)) {
            log.warn("Webhook POST de WhatsApp rechazado: firma X-Hub-Signature-256 ausente o inválida para phone_number_id [{}].", phoneNumberId);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        try {
            WhatsAppWebhookPayload payload = objectMapper.readValue(rawPayload, WhatsAppWebhookPayload.class);
            // Responder HTTP 200 inmediatamente a Meta para cumplir con el SLA de < 3000ms
            processIncomingPayloadAsync(payload);
            return ResponseEntity.ok("EVENT_RECEIVED");
        } catch (Exception ex) {
            log.warn("Webhook POST de WhatsApp inválido tras validar firma: {}", ex.getMessage());
            return ResponseEntity.badRequest().body("Invalid webhook payload");
        }
    }

    private String resolveAppSecret(String phoneNumberId) {
        if (phoneNumberId != null && !phoneNumberId.isBlank()) {
            String secretFromDb = configRepositoryPort.findByPhoneNumberId(phoneNumberId)
                    .map(WhatsAppConfig::appSecret)
                    .filter(s -> s != null && !s.isBlank())
                    .map(String::trim)
                    .orElse(null);
            if (secretFromDb != null) {
                return secretFromDb;
            }
        }
        return !configuredAppSecret.isBlank() ? configuredAppSecret : null;
    }

    private String extractPhoneNumberId(String rawPayload) {
        try {
            JsonNode root = objectMapper.readTree(rawPayload);
            JsonNode entries = root.path("entry");
            if (entries.isArray()) {
                for (JsonNode entry : entries) {
                    JsonNode changes = entry.path("changes");
                    if (changes.isArray()) {
                        for (JsonNode change : changes) {
                            String id = change.path("value").path("metadata").path("phone_number_id").asText("");
                            if (!id.isBlank()) {
                                return id.trim();
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    static boolean isValidHmacSha256Signature(String rawPayload, String signatureHeader, String appSecret) {
        if (rawPayload == null || signatureHeader == null || appSecret == null || appSecret.isBlank()) {
            return false;
        }
        String normalizedHeader = signatureHeader.trim().toLowerCase(Locale.ROOT);
        if (!normalizedHeader.startsWith("sha256=")) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKey = new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKey);
            byte[] digest = mac.doFinal(rawPayload.getBytes(StandardCharsets.UTF_8));
            String expected = "sha256=" + HexFormat.of().formatHex(digest);
            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    normalizedHeader.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception ex) {
            return false;
        }
    }

    @Async("whatsappTaskExecutor")
    public void processIncomingPayloadAsync(WhatsAppWebhookPayload payload) {
        if (payload == null || payload.getEntry() == null) {
            return;
        }

        for (WhatsAppWebhookPayload.Entry entry : payload.getEntry()) {
            if (entry.getChanges() == null) continue;

            for (WhatsAppWebhookPayload.Change change : entry.getChanges()) {
                if (change.getValue() == null) continue;
                WhatsAppWebhookPayload.Value val = change.getValue();

                String phoneNumberId = (val.getMetadata() != null) ? val.getMetadata().getPhoneNumberId() : null;
                if (phoneNumberId == null || val.getMessages() == null) continue;

                // Buscar tenant asociado a este phone_number_id
                Optional<WhatsAppConfig> configOpt = configRepositoryPort.findByPhoneNumberId(phoneNumberId);
                if (configOpt.isEmpty()) {
                    log.warn("No existe configuración para phone_number_id [{}]. Usando tenant por defecto [smak] para desarrollo.", phoneNumberId);
                    configOpt = configRepositoryPort.findByTenantId("smak");
                }
                if (configOpt.isEmpty()) {
                    log.warn("No existe configuración de tenant disponible para procesar el mensaje.");
                    continue;
                }
                WhatsAppConfig config = configOpt.get();

                java.util.Map<String, java.util.List<WhatsAppWebhookPayload.Message>> grouped = new java.util.LinkedHashMap<>();
                for (WhatsAppWebhookPayload.Message msg : val.getMessages()) {
                    if (msg.getId() != null && !idempotencyService.isFirstTime(msg.getId())) {
                        log.info("Mensaje duplicado de Meta ignorado para messageId: {}", msg.getId());
                        continue;
                    }
                    String fromKey = msg.getFrom() != null ? msg.getFrom() : "unknown";
                    grouped.computeIfAbsent(fromKey, k -> new java.util.ArrayList<>()).add(msg);
                }
                for (java.util.Map.Entry<String, java.util.List<WhatsAppWebhookPayload.Message>> senderEntry : grouped.entrySet()) {
                    String senderKey = (config.tenantId() != null ? config.tenantId() : "default") + ":" + senderEntry.getKey();
                    WhatsAppSenderBatchCoordinator.submitAndRun(
                            senderKey,
                            senderEntry.getValue(),
                            batch -> WhatsAppSenderBatchCoordinator.dispatchBatch(
                                    config,
                                    val,
                                    batch,
                                    notificationSenderPort,
                                    productVisionPort,
                                    singleMsg -> handleSingleMessage(config, val, singleMsg)
                            )
                    );
                }
            }
        }
    }

    private void handleSingleMessage(WhatsAppConfig config, WhatsAppWebhookPayload.Value val, WhatsAppWebhookPayload.Message msg) {
        String from = msg.getFrom();
        String contactName = "Cliente WhatsApp";
        if (val.getContacts() != null && !val.getContacts().isEmpty()) {
            WhatsAppWebhookPayload.Contact c = val.getContacts().get(0);
            if (c.getProfile() != null && c.getProfile().getName() != null) {
                contactName = c.getProfile().getName();
            }
        }

        String messageText = "";
        GeoLocation location = null;

        if ("text".equalsIgnoreCase(msg.getType()) && msg.getText() != null) {
            messageText = msg.getText().getBody();
        } else if ("location".equalsIgnoreCase(msg.getType()) && msg.getLocation() != null) {
            WhatsAppWebhookPayload.Location loc = msg.getLocation();
            location = new GeoLocation(loc.getLatitude(), loc.getLongitude(), loc.getAddress());
            messageText = (loc.getAddress() != null && !loc.getAddress().isBlank())
                    ? loc.getAddress()
                    : "Ubicación GPS enviada";
        } else if ("interactive".equalsIgnoreCase(msg.getType()) && msg.getInteractive() != null) {
            if (msg.getInteractive().getButtonReply() != null) {
                String btnId = msg.getInteractive().getButtonReply().getId();
                String btnTitle = msg.getInteractive().getButtonReply().getTitle();
                if ("btn_confirm".equalsIgnoreCase(btnId)) {
                    messageText = "Confirmar";
                } else if ("btn_modify".equalsIgnoreCase(btnId)) {
                    messageText = "Modificar datos";
                } else {
                    messageText = btnTitle != null ? btnTitle : btnId;
                }
            }
        }

        boolean isVoiceInput = ("audio".equalsIgnoreCase(msg.getType()) || "voice".equalsIgnoreCase(msg.getType())) && msg.getAudio() != null;
        if (isVoiceInput) {
            String mediaId = msg.getAudio().getId();
            String mimeType = msg.getAudio().getMimeType() != null ? msg.getAudio().getMimeType() : "audio/ogg";
            log.info("Nota de voz recibida de WhatsApp con MediaId: {}, descargando archivo de Meta...", mediaId);
            byte[] audioBytes = notificationSenderPort.downloadMedia(config, mediaId);
            if (audioBytes != null && audioBytes.length > 0) {
                log.info("Audio descargado con éxito de Meta ({} bytes). Transcribiendo con Whisper...", audioBytes.length);
                messageText = audioTranscriptionPort.transcribe(audioBytes, mimeType, "whatsapp_audio_" + mediaId + ".ogg");
            } else {
                log.warn("No se pudieron descargar los bytes del audio de Meta, ejecutando fallback de audio...");
                messageText = audioTranscriptionPort.transcribe(new byte[0], mimeType, "whatsapp_audio_" + mediaId + ".ogg");
            }
            log.info("Texto transcrito de nota de voz WA: '{}'", messageText);
        }

        boolean isImageInput = "image".equalsIgnoreCase(msg.getType()) && msg.getImage() != null;
        if (isImageInput) {
            String mediaId = msg.getImage().getId();
            String mimeType = msg.getImage().getMimeType() != null ? msg.getImage().getMimeType() : "image/jpeg";
            String userCaption = msg.getImage().getCaption();
            log.info("Imagen de producto recibida de WhatsApp con MediaId: {}, descargando archivo de Meta...", mediaId);
            byte[] imageBytes = notificationSenderPort.downloadMedia(config, mediaId);
            if (imageBytes != null && imageBytes.length > 0) {
                log.info("Imagen descargada con éxito de Meta ({} bytes). Analizando con GPT-4o-mini Vision...", imageBytes.length);
                ProductVisionPort.ProductVisionResult vision = productVisionPort.analyzeImage(
                        config.tenantId(), imageBytes, mimeType, userCaption);
                if (vision != null && vision.hasSku()) {
                    log.info("SKU detectado en imagen: [{}] (Producto: {}, Precio: {})", vision.sku(), vision.productName(), vision.detectedPrice());
                    messageText = "Quiero el producto con SKU " + vision.sku()
                            + (vision.productName() != null ? " (" + vision.productName() + ")" : "")
                            + (userCaption != null && !userCaption.isBlank() ? ". Mensaje del cliente: " + userCaption : "");
                } else if (vision != null && vision.hasProduct() && !vision.isNonProductImage()) {
                    log.info("Producto detectado por visión: [{}] (Precio: {})", vision.productName(), vision.detectedPrice());
                    messageText = "Quiero comprar " + vision.productName()
                            + (vision.detectedPrice() != null ? " de L." + vision.detectedPrice() : "")
                            + (userCaption != null && !userCaption.isBlank() ? ". Mensaje del cliente: " + userCaption : "");
                } else if (vision != null && vision.isNonProductImage()) {
                    if (userCaption != null && !userCaption.isBlank()) {
                        messageText = userCaption;
                    } else {
                        log.info("Imagen no comercial detectada ({}) para remitente {}; respondiendo sin iniciar pitch.",
                                vision.imageType(), msg.getFrom());
                        notificationSenderPort.sendText(config, msg.getFrom(),
                                WhatsAppSenderBatchCoordinator.nonProductImageMessage(vision.imageType()));
                        return;
                    }
                } else if (userCaption != null && !userCaption.isBlank()) {
                    messageText = userCaption;
                } else {
                    notificationSenderPort.sendText(config, msg.getFrom(),
                            "Recibí tu imagen, pero no pude identificar qué mueble buscas. ¿Me compartes el nombre del modelo o una foto más clara del producto?");
                    return;
                }
            } else if (userCaption != null && !userCaption.isBlank()) {
                messageText = userCaption;
            } else {
                notificationSenderPort.sendText(config, msg.getFrom(),
                        "Recibí tu imagen, pero no pude leerla en este momento. ¿Me compartes el nombre del producto o en qué te puedo ayudar?");
                return;
            }
            log.info("Texto interpretado para el motor comercial a partir de imagen WA: '{}'", messageText);
        }

        log.info("Mensaje WA entrante de [{}] para tenant [{}]: '{}'", from, config.tenantId(), messageText);

        // Fase 2: Activar marca de leído e indicador de escritura en WhatsApp ("Escribiendo...")
        if (msg.getId() != null && !msg.getId().isBlank()) {
            notificationSenderPort.markAsReadAndTyping(config, msg.getId());
        }

        IncomingMessage incoming = new IncomingMessage(
                config.tenantId(),
                Channel.WHATSAPP,
                from,
                messageText,
                location,
                "Meta WhatsApp Cloud API"
        );

        try {
            BotReply reply = processMessageUseCase.process(incoming);

            // Fase 2: Pausa orgánica (1.5 segundos) para simular tiempo de lectura y tipeo humano
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {}

            // 1. Si el cliente envió audio, responder con nota de voz TTS sintetizada
            if (isVoiceInput) {
                log.info("Cliente envió nota de voz. Sintetizando respuesta con TTS...");
                byte[] voiceReplyBytes = textToSpeechPort.synthesize(reply.text());
                if (voiceReplyBytes != null && voiceReplyBytes.length > 0) {
                    notificationSenderPort.sendAudio(config, from, voiceReplyBytes, "audio/mpeg");
                }
            }

            // 2. Despachar respuesta complementaria (botones interactivos, video real, imágenes o texto) hacia WhatsApp
            boolean isConfirmationStep = reply.step() == com.smakbot.core.domain.model.CheckoutStep.CONFIRM;
            java.util.List<String> images = (reply.images() != null) ? reply.images() : java.util.List.of();
            String videoUrl = (reply.videoUrl() != null && !reply.videoUrl().isBlank()) ? reply.videoUrl() : null;

            if (isConfirmationStep) {
                // Si el cliente pidió fotos reales, galería o video real estando en CONFIRM,
                // despachar primero la media adjunta y luego los botones de Confirmar / Modificar.
                boolean dispatchedMedia = false;
                if (!images.isEmpty()) {
                    sendNativeAlbum(config, from, images);
                    dispatchedMedia = true;
                }
                if (videoUrl != null) {
                    notificationSenderPort.sendVideo(config, from, videoUrl, "");
                    dispatchedMedia = true;
                }
                if (dispatchedMedia) {
                    try {
                        Thread.sleep(400);
                    } catch (InterruptedException ignored) {}
                }
                // Enviar botones interactivos nativos de WhatsApp para confirmación táctil
                java.util.List<NotificationSenderPort.WhatsAppButton> buttons = java.util.List.of(
                        new NotificationSenderPort.WhatsAppButton("btn_confirm", "Confirmar"),
                        new NotificationSenderPort.WhatsAppButton("btn_modify", "Modificar")
                );
                notificationSenderPort.sendInteractiveButtons(config, from, reply.text(), buttons);
            } else if (videoUrl != null && images.isEmpty()) {
                // Video real individual con el texto explicativo como pie
                notificationSenderPort.sendVideo(config, from, videoUrl, reply.text());
            } else if (images.size() == 1) {
                // Imagen individual: foto principal con el texto explicativo como pie de foto
                notificationSenderPort.sendImage(config, from, images.get(0), reply.text());
                if (videoUrl != null) {
                    notificationSenderPort.sendVideo(config, from, videoUrl, "");
                }
            } else if (images.size() > 1) {
                java.util.List<String> captions = (reply.imageCaptions() != null) ? reply.imageCaptions() : java.util.List.of();
                boolean hasNamedCaptions = !captions.isEmpty() && captions.size() == images.size();
                notificationSenderPort.sendText(config, from, reply.text());

                if (hasNamedCaptions) {
                    sendNamedAlbum(config, from, images, captions);
                } else {
                    boolean carouselDispatched = false;
                    if (!carouselTemplateName.isBlank()) {
                        java.util.List<NotificationSenderPort.CarouselCard> cards = new java.util.ArrayList<>();
                        for (int i = 0; i < Math.min(images.size(), 10); i++) {
                            String imgUrl = images.get(i);
                            if (imgUrl != null && !imgUrl.isBlank()) {
                                cards.add(new NotificationSenderPort.CarouselCard(i, imgUrl));
                            }
                        }
                        if (cards.size() >= 2) {
                            log.info("Despachando plantilla carrusel [{}] con {} tarjetas a {}", carouselTemplateName, cards.size(), from);
                            carouselDispatched = notificationSenderPort.sendCarouselTemplate(
                                    config, from, carouselTemplateName, carouselTemplateLang, null, cards);
                        }
                    }

                    if (!carouselDispatched) {
                        if (!carouselTemplateName.isBlank()) {
                            log.warn("Plantilla carrusel [{}] no pudo ser enviada. Ejecutando fallback a álbum nativo de WhatsApp.", carouselTemplateName);
                        }
                        sendNativeAlbum(config, from, images);
                    }
                }
                if (videoUrl != null) {
                    notificationSenderPort.sendVideo(config, from, videoUrl, "");
                }
            } else {
                notificationSenderPort.sendText(config, from, reply.text());
            }
        } catch (Exception ex) {
            log.error("Error al procesar mensaje WA de {}: {}", from, ex.getMessage(), ex);
        }
    }

    private void sendNamedAlbum(WhatsAppConfig config, String to, java.util.List<String> images, java.util.List<String> captions) {
        for (int i = 0; i < images.size(); i++) {
            String imgUrl = images.get(i);
            String caption = (i < captions.size() && captions.get(i) != null && !captions.get(i).isBlank())
                    ? captions.get(i)
                    : null;
            if (imgUrl != null && !imgUrl.isBlank()) {
                try {
                    Thread.sleep(120);
                } catch (InterruptedException ignored) {}
                notificationSenderPort.sendImage(config, to, imgUrl, caption);
            }
        }
    }

    private void sendNativeAlbum(WhatsAppConfig config, String to, java.util.List<String> images) {
        for (String extraImage : images) {
            if (extraImage != null && !extraImage.isBlank()) {
                try {
                    Thread.sleep(120);
                } catch (InterruptedException ignored) {}
                notificationSenderPort.sendImage(config, to, extraImage, null);
            }
        }
    }
}
