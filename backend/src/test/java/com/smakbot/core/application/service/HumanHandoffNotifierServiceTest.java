package com.smakbot.core.application.service;

import com.smakbot.core.domain.model.Channel;
import com.smakbot.core.domain.model.ChatSession;
import com.smakbot.core.domain.model.CheckoutDraft;
import com.smakbot.core.domain.model.IncomingMessage;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.WhatsAppConfig;
import com.smakbot.core.domain.ports.out.NotificationSenderPort;
import com.smakbot.core.domain.ports.out.WhatsAppConfigRepositoryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class HumanHandoffNotifierServiceTest {

    private WhatsAppConfigRepositoryPort whatsAppConfigRepo;
    private NotificationSenderPort notificationSender;
    private HandoffSseBroker sseBroker;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private HumanHandoffNotifierService notifier;

    private WhatsAppConfig smakConfig;
    private Product gamerChair;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        whatsAppConfigRepo = mock(WhatsAppConfigRepositoryPort.class);
        notificationSender = mock(NotificationSenderPort.class);
        sseBroker = mock(HandoffSseBroker.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        smakConfig = new WhatsAppConfig(
                "smak", "10987654321", "waba-1", "token", "verify", "secret", "50433062631", true
        );
        when(whatsAppConfigRepo.findByTenantId("smak")).thenReturn(Optional.of(smakConfig));

        gamerChair = new Product(
                UUID.randomUUID(), "smak", "ART0001",
                "Silla Gamer Smak - Giratoria 360º Reclinable", "Silla gamer",
                new BigDecimal("2499.00"), new BigDecimal("1899.00"), 20,
                "65x65x125 cm", "130 kg", "Negro", "Sillas Gamer",
                List.of("silla gamer"), List.of(), true
        );

        // Executor síncrono (Runnable::run) para aserciones deterministas en pruebas unitarias
        notifier = new HumanHandoffNotifierService(
                whatsAppConfigRepo, notificationSender, sseBroker, redisTemplate, true, Runnable::run
        );
    }

    @Test
    @DisplayName("Al entrar en HUMAN dispara alerta WhatsApp estructurada y evento SSE aislado por tenantId")
    void testNotifyHandoffDispatchesWhatsAppAndSse() {
        String sessionId = "smak:WHATSAPP:50499887766";
        String expectedKey = HumanHandoffNotifierService.buildDedupeKey("smak", sessionId);
        when(valueOps.setIfAbsent(expectedKey, "1", Duration.ofHours(4))).thenReturn(true);

        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        session.addTurn("user", "Hola, quiero cotizar silla gamer");
        session.addTurn("assistant", "Claro, cuesta L.1,899");
        session.addTurn("user", "Necesito 6 unidades para mi oficina en Tegucigalpa");

        CheckoutDraft draft = CheckoutDraft.start(gamerChair, 6, "SMAK-ORD-1099", true);
        draft.name = "Carlos Mendoza";
        draft.address = "Col. Palmira, Tegucigalpa";
        draft.phone = "50499887766";

        IncomingMessage msg = new IncomingMessage(
                "smak", Channel.WHATSAPP, "50499887766", "Necesito 6 unidades para mi oficina en Tegucigalpa", null
        );

        boolean sent = notifier.notifyHandoff(
                "smak", msg, session, draft, gamerChair, "Mayoreo (>= 5 piezas / >= 2 sets)", 6
        );

        assertTrue(sent, "Debe emitir alerta en el primer escalamiento");

        ArgumentCaptor<HandoffAlertEvent> sseCaptor = ArgumentCaptor.forClass(HandoffAlertEvent.class);
        verify(sseBroker, times(1)).publish(eq("smak"), sseCaptor.capture());
        HandoffAlertEvent event = sseCaptor.getValue();
        assertEquals("smak", event.tenantId());
        assertEquals(sessionId, event.sessionId());
        assertEquals("Carlos Mendoza", event.customerName());
        assertEquals("https://wa.me/50499887766", event.whatsappDirectLink());
        assertEquals(2, event.recentMessages().size());

        ArgumentCaptor<String> waMsgCaptor = ArgumentCaptor.forClass(String.class);
        verify(notificationSender, times(1)).sendText(eq(smakConfig), eq("50433062631"), waMsgCaptor.capture());
        String waText = waMsgCaptor.getValue();
        assertTrue(waText.contains("Mayoreo (>= 5 piezas / >= 2 sets)"));
        assertTrue(waText.contains("Carlos Mendoza"));
        assertTrue(waText.contains("6x Silla Gamer Smak"));
        assertTrue(waText.contains("https://wa.me/50499887766"));
    }

    @Test
    @DisplayName("Segundo mensaje en misma sesión HUMAN NO envía alerta WhatsApp ni SSE duplicada (dedupe Redis 4h)")
    void testDuplicateHandoffBlockedByRedisDeduplication() {
        String sessionId = "smak:WHATSAPP:50499112233";
        String key = HumanHandoffNotifierService.buildDedupeKey("smak", sessionId);
        when(valueOps.setIfAbsent(key, "1", Duration.ofHours(4)))
                .thenReturn(true)
                .thenReturn(false);

        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        IncomingMessage msg1 = new IncomingMessage("smak", Channel.WHATSAPP, "50499112233", "Quiero hablar con un asesor", null);
        IncomingMessage msg2 = new IncomingMessage("smak", Channel.WHATSAPP, "50499112233", "Alguien me atiende?", null);

        assertTrue(notifier.notifyHandoff("smak", msg1, session, null, gamerChair, "Solicitud de asesor humano", 1));
        assertFalse(notifier.notifyHandoff("smak", msg2, session, null, gamerChair, "Solicitud de asesor humano", 1));

        verify(sseBroker, times(1)).publish(eq("smak"), any(HandoffAlertEvent.class));
        verify(notificationSender, times(1)).sendText(eq(smakConfig), eq("50433062631"), anyString());

        notifier.clearHandoffNotification("smak", sessionId);
        verify(redisTemplate, times(1)).delete(key);
    }

    @Test
    @DisplayName("Fallo en WhatsApp Cloud API al notificar al vendedor NO lanza excepción hacia el flujo del cliente")
    void testWhatsAppFailureDoesNotPropagateToCustomerFlow() {
        String sessionId = "smak:WHATSAPP:50499000011";
        String key = HumanHandoffNotifierService.buildDedupeKey("smak", sessionId);
        when(valueOps.setIfAbsent(key, "1", Duration.ofHours(4))).thenReturn(true);
        doThrow(new RuntimeException("Meta Graph API 503 Service Unavailable"))
                .when(notificationSender).sendText(any(), anyString(), anyString());

        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        IncomingMessage msg = new IncomingMessage("smak", Channel.WHATSAPP, "50499000011", "Quiero 8 sillas", null);

        boolean result = assertDoesNotThrow(() ->
                notifier.notifyHandoff("smak", msg, session, null, gamerChair, "Mayoreo (>= 5 piezas / >= 2 sets)", 8)
        );
        assertTrue(result);
        verify(sseBroker, times(1)).publish(eq("smak"), any(HandoffAlertEvent.class));
        verify(notificationSender, times(1)).sendText(eq(smakConfig), eq("50433062631"), anyString());
    }

    @Test
    @DisplayName("buildCustomerDirectContactSuffix genera enlace wa.me prellenado con producto, cantidad y teléfono del tenant")
    void testBuildCustomerDirectContactSuffixIncludesDirectWhatsAppLink() {
        String suffix = notifier.buildCustomerDirectContactSuffix("smak", null, gamerChair, 5, true);
        assertTrue(suffix.contains("https://wa.me/50433062631?text="), "Debe incluir enlace wa.me directo: " + suffix);
        assertTrue(suffix.contains("+504 3306-2631"), "Debe incluir teléfono formateado: " + suffix);
        assertTrue(suffix.contains("especialista de mayoreo"), "Debe mencionar especialista de mayoreo: " + suffix);
    }
}
