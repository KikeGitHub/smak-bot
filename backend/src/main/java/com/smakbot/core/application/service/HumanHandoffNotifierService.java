package com.smakbot.core.application.service;

import com.smakbot.core.application.engine.Money;
import com.smakbot.core.domain.model.Channel;
import com.smakbot.core.domain.model.ChatSession;
import com.smakbot.core.domain.model.CheckoutDraft;
import com.smakbot.core.domain.model.ConversationTurn;
import com.smakbot.core.domain.model.IncomingMessage;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.model.WhatsAppConfig;
import com.smakbot.core.domain.ports.out.NotificationSenderPort;
import com.smakbot.core.domain.ports.out.WhatsAppConfigRepositoryPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Servicio de Handoff Humano en Tiempo Real:
 * - Deduplica alertas en Redis por 4 horas (`smakbot:handoff:notified:{tenantId}:{sessionId}`).
 * - Emite alerta SSE instantánea al Panel Admin del tenant (`handoff_alert`).
 * - Envía alerta estructurada por WhatsApp Cloud API al `salesAlertPhone` del tenant de forma asíncrona
 *   sin bloquear ni interrumpir nunca la respuesta al cliente.
 */
@Service
public class HumanHandoffNotifierService {

    private static final Logger log = LoggerFactory.getLogger(HumanHandoffNotifierService.class);
    static final String REDIS_KEY_PREFIX = "smakbot:handoff:notified:";
    static final Duration DEDUPE_TTL = Duration.ofHours(4);

    private final WhatsAppConfigRepositoryPort whatsAppConfigRepo;
    private final NotificationSenderPort notificationSender;
    private final HandoffSseBroker sseBroker;
    private final StringRedisTemplate redisTemplate;
    private final boolean redisEnabled;
    private final Executor asyncExecutor;

    private final Map<String, Instant> memoryDedupeFallback = new ConcurrentHashMap<>();

    @Autowired
    public HumanHandoffNotifierService(
            WhatsAppConfigRepositoryPort whatsAppConfigRepo,
            NotificationSenderPort notificationSender,
            HandoffSseBroker sseBroker,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            @Value("${smakbot.redis.enabled:true}") boolean redisEnabled,
            @Qualifier("whatsappTaskExecutor") ObjectProvider<Executor> executorProvider) {
        this(
                whatsAppConfigRepo,
                notificationSender,
                sseBroker,
                redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null,
                redisEnabled,
                executorProvider != null ? executorProvider.getIfAvailable() : null
        );
    }

    public HumanHandoffNotifierService(
            WhatsAppConfigRepositoryPort whatsAppConfigRepo,
            NotificationSenderPort notificationSender,
            HandoffSseBroker sseBroker,
            StringRedisTemplate redisTemplate,
            boolean redisEnabled,
            Executor asyncExecutor) {
        this.whatsAppConfigRepo = whatsAppConfigRepo;
        this.notificationSender = notificationSender;
        this.sseBroker = sseBroker;
        this.redisTemplate = redisTemplate;
        this.redisEnabled = redisEnabled;
        this.asyncExecutor = asyncExecutor;
    }

    /**
     * Dispara el flujo de notificación de handoff humano (SSE + WhatsApp) deduplicado por sesión.
     * Nunca lanza excepciones hacia el flujo conversacional del cliente.
     *
     * @return true si se emitió una nueva alerta; false si fue deduplicada o ignorada.
     */
    public boolean notifyHandoff(
            String tenantId,
            IncomingMessage incomingMessage,
            ChatSession session,
            CheckoutDraft draftSnapshot,
            Product product,
            String reason,
            Integer requestedQuantity) {
        if (tenantId == null || tenantId.isBlank() || session == null || session.getId() == null) {
            return false;
        }
        String safeTenant = tenantId.trim();
        String sessionId = session.getId();

        try {
            if (!tryAcquireNotificationSlot(safeTenant, sessionId)) {
                log.debug("Alerta de handoff omitida por deduplicación Redis [tenant={}, session={}]", safeTenant, sessionId);
                return false;
            }

            HandoffAlertEvent event = buildAlertEvent(
                    safeTenant, incomingMessage, session, draftSnapshot, product, reason, requestedQuantity
            );

            // 1. Emitir evento SSE en tiempo real al Panel Admin del tenant
            try {
                if (sseBroker != null) {
                    sseBroker.publish(safeTenant, event);
                }
            } catch (Exception sseEx) {
                log.warn("Error emitiendo evento SSE de handoff [tenant={}, session={}]: {}", safeTenant, sessionId, sseEx.getMessage());
            }

            // 2. Despachar alerta por WhatsApp Cloud API de forma asíncrona (no bloqueante)
            Runnable whatsappTask = () -> dispatchWhatsAppAlertSafely(safeTenant, event);
            if (asyncExecutor != null) {
                asyncExecutor.execute(whatsappTask);
            } else {
                CompletableFuture.runAsync(whatsappTask);
            }
            return true;
        } catch (Exception ex) {
            log.warn("Error inesperado en HumanHandoffNotifierService [tenant={}, session={}]: {}",
                    safeTenant, sessionId, ex.getMessage());
            return false;
        }
    }

    /**
     * Resuelve el teléfono directo del especialista/ventas configurado en WhatsAppConfig (salesAlertPhone),
     * con fallback a tenant.phoneContact(), formateado para mostrar al cliente (ej. "+504 3306-2631").
     */
    public String resolveDirectSalesPhone(String tenantId, Tenant tenant) {
        String rawPhone = null;
        if (whatsAppConfigRepo != null && tenantId != null && !tenantId.isBlank()) {
            rawPhone = whatsAppConfigRepo.findByTenantId(tenantId.trim())
                    .map(WhatsAppConfig::salesAlertPhone)
                    .filter(s -> s != null && !s.isBlank())
                    .orElse(null);
        }
        if ((rawPhone == null || rawPhone.isBlank()) && tenant != null && tenant.phoneContact() != null && !tenant.phoneContact().isBlank()) {
            rawPhone = tenant.phoneContact();
        }
        if (rawPhone == null || rawPhone.isBlank()) {
            return "";
        }
        String digits = rawPhone.replaceAll("\\D", "");
        if (digits.length() < 8) {
            return "";
        }
        if (digits.length() == 8) {
            digits = "504" + digits;
        }
        return formatDisplayPhone(digits);
    }

    /**
     * Construye el enlace directo de WhatsApp (https://wa.me/{salesAlertPhone}?text=...)
     * para entregárselo al cliente al escalar a HUMAN, evitando que quede esperando sin contacto.
     */
    public String buildCustomerDirectContactSuffix(
            String tenantId,
            Tenant tenant,
            Product product,
            Integer requestedQuantity,
            boolean isWholesale) {
        String formattedPhone = resolveDirectSalesPhone(tenantId, tenant);
        if (formattedPhone.isBlank()) {
            return "";
        }
        String digits = formattedPhone.replaceAll("\\D", "");
        String prefillText;
        if (isWholesale && product != null) {
            int qty = (requestedQuantity != null && requestedQuantity > 0) ? requestedQuantity : 5;
            prefillText = "Hola, quiero cotizar " + qty + " unidades de " + product.name();
        } else if (product != null) {
            prefillText = "Hola, necesito asesoría personalizada sobre " + product.name();
        } else {
            prefillText = "Hola, necesito atención personalizada con un asesor";
        }
        String encodedText = URLEncoder.encode(prefillText, StandardCharsets.UTF_8).replace("+", "%20");
        String waLink = "https://wa.me/" + digits + "?text=" + encodedText;
        String roleLabel = isWholesale ? "especialista de mayoreo" : "asesor comercial";
        return "\n\nYa enviamos tu solicitud a nuestro " + roleLabel
                + ". También puedes escribirle directamente aquí: " + waLink
                + " (teléfono " + formattedPhone + ").";
    }

    private String formatDisplayPhone(String digits) {
        if (digits.length() == 11 && digits.startsWith("504")) {
            return "+504 " + digits.substring(3, 7) + "-" + digits.substring(7);
        }
        return "+" + digits;
    }

    /**
     * Limpia la clave de deduplicación en Redis cuando el asesor devuelve el control al bot o se reinicia la sesión.
     */
    public void clearHandoffNotification(String tenantId, String sessionId) {
        if (tenantId == null || tenantId.isBlank() || sessionId == null || sessionId.isBlank()) {
            return;
        }
        String key = buildDedupeKey(tenantId.trim(), sessionId.trim());
        memoryDedupeFallback.remove(key);
        if (redisEnabled && redisTemplate != null) {
            try {
                redisTemplate.delete(key);
            } catch (Exception ex) {
                log.warn("No se pudo limpiar clave de deduplicación de handoff [{}]: {}", key, ex.getMessage());
            }
        }
    }

    private void dispatchWhatsAppAlertSafely(String tenantId, HandoffAlertEvent event) {
        try {
            if (whatsAppConfigRepo == null || notificationSender == null) {
                return;
            }
            Optional<WhatsAppConfig> configOpt = whatsAppConfigRepo.findByTenantId(tenantId);
            if (configOpt.isEmpty()) {
                log.debug("No existe WhatsAppConfig para tenant [{}]; omitiendo alerta WhatsApp de handoff.", tenantId);
                return;
            }
            WhatsAppConfig config = configOpt.get();
            if (!config.handoffAlertEnabled()) {
                log.debug("Alertas de handoff deshabilitadas para tenant [{}].", tenantId);
                return;
            }
            String alertPhone = config.salesAlertPhone();
            if (alertPhone == null || alertPhone.isBlank()) {
                log.debug("salesAlertPhone no configurado para tenant [{}]; omitiendo alerta WhatsApp.", tenantId);
                return;
            }

            String messageBody = formatWhatsAppAlertMessage(event);
            notificationSender.sendText(config, alertPhone.trim(), messageBody);
            log.info("Alerta de handoff humano enviada por WhatsApp [tenant={}, session={}, to={}]",
                    tenantId, event.sessionId(), alertPhone.trim());
        } catch (Exception ex) {
            log.warn("Fallo enviando alerta de handoff por WhatsApp [tenant={}, session={}]: {}",
                    tenantId, event.sessionId(), ex.getMessage());
        }
    }

    private boolean tryAcquireNotificationSlot(String tenantId, String sessionId) {
        String key = buildDedupeKey(tenantId, sessionId);
        if (redisEnabled && redisTemplate != null) {
            try {
                Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key, "1", DEDUPE_TTL);
                return Boolean.TRUE.equals(acquired);
            } catch (Exception ex) {
                log.warn("Redis no disponible para deduplicar handoff [{}]. Usando memoria local: {}", key, ex.getMessage());
            }
        }
        Instant now = Instant.now();
        Instant expiresAt = now.plus(DEDUPE_TTL);
        boolean[] acquired = {false};
        memoryDedupeFallback.compute(key, (k, existingExpiry) -> {
            if (existingExpiry == null || now.isAfter(existingExpiry)) {
                acquired[0] = true;
                return expiresAt;
            }
            return existingExpiry;
        });
        return acquired[0];
    }

    static String buildDedupeKey(String tenantId, String sessionId) {
        return REDIS_KEY_PREFIX + tenantId + ":" + sessionId;
    }

    private HandoffAlertEvent buildAlertEvent(
            String tenantId,
            IncomingMessage incomingMessage,
            ChatSession session,
            CheckoutDraft draft,
            Product product,
            String reason,
            Integer requestedQuantity) {

        Channel channel = incomingMessage != null && incomingMessage.channel() != null
                ? incomingMessage.channel()
                : (session.getChannel() != null ? session.getChannel() : Channel.WEB);

        String customerName = (draft != null && draft.name != null && !draft.name.isBlank())
                ? draft.name.trim()
                : "Cliente sin nombre registrado";

        String customerPhone = resolveCustomerPhone(incomingMessage, draft);
        String customerAddress = (draft != null && draft.address != null && !draft.address.isBlank())
                ? draft.address.trim()
                : "No registrada";

        String productName = product != null
                ? product.name()
                : (draft != null && draft.productName != null ? draft.productName : "Consulta general");

        int qty = requestedQuantity != null && requestedQuantity > 0
                ? requestedQuantity
                : (draft != null && draft.quantity > 0 ? draft.quantity : 1);

        String estimatedTotal = "Por cotizar";
        if (product != null && product.salePrice() != null) {
            estimatedTotal = Money.lempiras(product.salePrice().multiply(BigDecimal.valueOf(qty)));
        } else if (draft != null && draft.total != null && draft.total.compareTo(BigDecimal.ZERO) > 0) {
            estimatedTotal = Money.lempiras(draft.total);
        }

        List<String> recentUserMsgs = extractLastThreeCustomerMessages(session, incomingMessage);

        String cleanDigits = customerPhone != null ? customerPhone.replaceAll("\\D", "") : "";
        String waLink = (channel == Channel.WHATSAPP && cleanDigits.length() >= 8)
                ? "https://wa.me/" + cleanDigits
                : null;

        String effectiveReason = (reason != null && !reason.isBlank())
                ? reason
                : "Solicitud de asesor humano";

        String summary = product != null || draft != null
                ? qty + "x " + productName + " (" + estimatedTotal + ")"
                : effectiveReason;

        return new HandoffAlertEvent(
                tenantId,
                session.getId(),
                channel.name(),
                customerName,
                customerPhone != null && !customerPhone.isBlank() ? customerPhone : "No disponible",
                customerAddress,
                effectiveReason,
                summary,
                productName,
                qty,
                estimatedTotal,
                recentUserMsgs,
                waLink,
                OffsetDateTime.now()
        );
    }

    private String resolveCustomerPhone(IncomingMessage incomingMessage, CheckoutDraft draft) {
        if (draft != null && draft.phone != null && !draft.phone.isBlank()) {
            return draft.phone.trim();
        }
        if (incomingMessage != null
                && incomingMessage.channel() == Channel.WHATSAPP
                && incomingMessage.customerId() != null
                && !incomingMessage.customerId().isBlank()) {
            return incomingMessage.customerId().trim();
        }
        return null;
    }

    private List<String> extractLastThreeCustomerMessages(ChatSession session, IncomingMessage incomingMessage) {
        List<String> userMessages = new ArrayList<>();
        if (session != null && session.getHistory() != null) {
            for (ConversationTurn turn : session.getHistory()) {
                if (turn != null && "user".equalsIgnoreCase(turn.role())
                        && turn.content() != null && !turn.content().isBlank()) {
                    userMessages.add(turn.content().trim());
                }
            }
        }
        String currentText = incomingMessage != null && incomingMessage.text() != null
                ? incomingMessage.text().trim()
                : "";
        if (!currentText.isBlank() && (userMessages.isEmpty() || !userMessages.get(userMessages.size() - 1).equals(currentText))) {
            userMessages.add(currentText);
        }
        if (userMessages.isEmpty()) {
            return Collections.emptyList();
        }
        int start = Math.max(0, userMessages.size() - 3);
        return List.copyOf(userMessages.subList(start, userMessages.size()));
    }

    String formatWhatsAppAlertMessage(HandoffAlertEvent event) {
        StringBuilder sb = new StringBuilder();
        sb.append("ALERTA DE ESCALAMIENTO COMERCIAL\n");
        sb.append("Motivo: ").append(event.reason()).append("\n");
        sb.append("Canal: ").append(event.channel()).append("\n");
        sb.append("Cliente: ").append(event.customerName()).append("\n");
        sb.append("Teléfono: ").append(event.customerPhone()).append("\n");
        if (event.customerAddress() != null && !"No registrada".equals(event.customerAddress())) {
            sb.append("Dirección/Ciudad: ").append(event.customerAddress()).append("\n");
        }
        sb.append("Resumen: ").append(event.summary()).append("\n");

        if (event.recentMessages() != null && !event.recentMessages().isEmpty()) {
            sb.append("\nÚltimos mensajes del cliente:\n");
            for (String m : event.recentMessages()) {
                sb.append("- ").append(m).append("\n");
            }
        }
        if (event.whatsappDirectLink() != null && !event.whatsappDirectLink().isBlank()) {
            sb.append("\nResponder directo: ").append(event.whatsappDirectLink());
        }
        return sb.toString().trim();
    }
}
