package com.smakbot.core.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.domain.model.BotReply;
import com.smakbot.core.domain.model.Channel;
import com.smakbot.core.domain.model.ChatSession;
import com.smakbot.core.domain.model.CheckoutDraft;
import com.smakbot.core.domain.model.CheckoutStep;
import com.smakbot.core.domain.model.IncomingMessage;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.AiSalesAssistantPort;
import com.smakbot.core.domain.ports.out.AiSalesAssistantPort.AssistantDecision;
import com.smakbot.core.domain.ports.out.AiSalesAssistantPort.DraftUpdate;
import com.smakbot.core.domain.ports.out.AiSalesAssistantPort.MessageIntent;
import com.smakbot.core.domain.ports.out.ChatSessionRepositoryPort;
import com.smakbot.core.domain.ports.out.OrderRepositoryPort;
import com.smakbot.core.domain.ports.out.ProductRepositoryPort;
import com.smakbot.core.domain.ports.out.TenantRepositoryPort;
import com.smakbot.core.infrastructure.adapter.out.openai.OpenAiSalesAssistantAdapter;
import com.smakbot.core.infrastructure.persistence.entity.BotRuleEntity;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataBotRuleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SalesEngineCongruenceRegressionTest {

    private TenantRepositoryPort tenantRepo;
    private ProductRepositoryPort productRepo;
    private OrderRepositoryPort orderRepo;
    private SpringDataBotRuleRepository botRuleRepo;
    private ChatSessionRepositoryPort sessionRepo;
    private Map<String, ChatSession> sessionStore;
    private SalesEngineService salesEngine;

    private Tenant smakTenant;
    private Product gamerChair;

    @BeforeEach
    void setUp() {
        tenantRepo = mock(TenantRepositoryPort.class);
        productRepo = mock(ProductRepositoryPort.class);
        orderRepo = mock(OrderRepositoryPort.class);
        botRuleRepo = mock(SpringDataBotRuleRepository.class);
        sessionStore = new ConcurrentHashMap<>();
        sessionRepo = new ChatSessionRepositoryPort() {
            @Override
            public Optional<ChatSession> findById(String sessionId) {
                return Optional.ofNullable(sessionStore.get(sessionId));
            }

            @Override
            public ChatSession save(ChatSession session) {
                sessionStore.put(session.getId(), session);
                return session;
            }

            @Override
            public void deleteById(String sessionId) {
                sessionStore.remove(sessionId);
            }
        };

        smakTenant = new Tenant(
                "smak",
                "SMAK Muebles",
                "Honduras",
                "HNL",
                "+504 3306-2631",
                true
        );
        gamerChair = new Product(
                UUID.randomUUID(),
                "smak",
                "SMK-GAM-001",
                "Silla Gamer Smak - Giratoria 360° Reclinable",
                "Silla gamer ergonómica con soporte lumbar.",
                new BigDecimal("4990"),
                new BigDecimal("3990"),
                10,
                "65x65x125 cm",
                "130 kg",
                "Negro con Rojo",
                "Sillas Gamer",
                List.of("silla", "gamer", "reclinable"),
                List.of("https://cdn.example.com/gamer.jpg"),
                true
        );

        when(tenantRepo.findById("smak")).thenReturn(Optional.of(smakTenant));
        when(productRepo.findActiveByTenant("smak")).thenReturn(List.of(gamerChair));
        when(orderRepo.countByTenant("smak")).thenReturn(12L);
        when(orderRepo.existsByOrderNumber(any())).thenReturn(false);

        BotRuleEntity forzaRule = new BotRuleEntity();
        forzaRule.setId("rule-forza");
        forzaRule.setTenantId("smak");
        forzaRule.setName("Envíos por Forza u otra Paquetería");
        forzaRule.setCategory("Envíos y Entregas");
        forzaRule.setType("FAQ");
        forzaRule.setEnabled(true);
        forzaRule.setTrainingPhrases(List.of(
                "envios por forza",
                "entregas con forza",
                "trabajan con forza",
                "manejan forza"
        ));
        forzaRule.setResponse(
                "No trabajamos con Forza. Todos nuestros envíos en Honduras se realizan gratis a través de Cargo Expreso, directo a tu domicilio o en su agencia más cercana."
        );

        BotRuleEntity identityRule = new BotRuleEntity();
        identityRule.setId("rule-identity");
        identityRule.setTenantId("smak");
        identityRule.setName("Identidad del Asesor (IA / Persona)");
        identityRule.setCategory("Atención");
        identityRule.setType("FAQ");
        identityRule.setEnabled(true);
        identityRule.setTrainingPhrases(List.of(
                "eres una ia",
                "eres ia",
                "eres un bot",
                "eres robot"
        ));
        identityRule.setResponse(
                "Soy el asesor virtual de SMAK, estoy aquí para ayudarte con información de nuestros muebles, envíos en Honduras y ayudarte a apartar tu pedido."
        );

        when(botRuleRepo.findByTenantIdOrderByCreatedAtAsc("smak"))
                .thenReturn(List.of(forzaRule, identityRule));

        AiSalesAssistantPort fallbackAssistant = new OpenAiSalesAssistantAdapter(
                "",
                "gpt-4.1-mini",
                "https://api.openai.com/v1",
                new ObjectMapper()
        );
        salesEngine = new SalesEngineService(
                tenantRepo, productRepo, orderRepo, sessionRepo, fallbackAssistant, botRuleRepo, null, null, null
        );
    }

    @Test
    @DisplayName("Imagen 1: 'entregas con forza' en paso NAME NO se guarda como nombre y responde directo 'No'")
    void testForzaQuestionInNameStepNeverSavedAsName() {
        String cid = "5215565059006-img1";

        BotReply start = salesEngine.process(new IncomingMessage(
                "smak", Channel.WHATSAPP, cid, "Quiero comprar la Silla Gamer Smak", null
        ));
        assertEquals(CheckoutStep.NAME, start.step());

        BotReply reply = salesEngine.process(new IncomingMessage(
                "smak", Channel.WHATSAPP, cid, "entregas con forza", null
        ));

        assertEquals(CheckoutStep.NAME, reply.step(), "Debe mantenerse en NAME esperando nombre real");
        assertNotNull(reply.orderDraft());
        assertTrue(reply.orderDraft().name == null || reply.orderDraft().name.isBlank(),
                "NUNCA debe guardar 'entregas con forza' como nombre");
        assertTrue(reply.text().startsWith("No trabajamos con Forza"),
                "Debe iniciar directo negando Forza y aclarando Cargo Expreso: " + reply.text());
        assertTrue(reply.text().contains("Cargo Expreso"));
        assertTrue(reply.text().toLowerCase().contains("nombre completo"));
        assertFalse(reply.text().contains("*"), "No debe contener asteriscos");
    }

    @Test
    @DisplayName("Imagen 2: 'pregunte si entregas con forza' en paso QUANTITY no confirma cantidad=1 ni avanza a ADDRESS")
    void testRepeatedForzaComplaintDuringQuantityAndAddressNeverAdvances() {
        String cid = "5215565059006-img2";
        String sessionId = ChatSession.buildId("smak", Channel.WHATSAPP, cid);

        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        session.setSelectedSku(gamerChair.sku());
        CheckoutDraft draft = CheckoutDraft.start(gamerChair, 1, "SMAK-ORD-1012", false);
        draft.name = "Enrique Dominguez";
        session.setCheckout(draft);
        session.setStep(CheckoutStep.QUANTITY);
        sessionStore.put(sessionId, session);

        BotReply replyQty = salesEngine.process(new IncomingMessage(
                "smak", Channel.WHATSAPP, cid, "pregunte si entregas con forza", null
        ));

        assertEquals(CheckoutStep.QUANTITY, replyQty.step(), "No debe avanzar a ADDRESS ante queja sobre Forza");
        assertFalse(replyQty.orderDraft().quantityConfirmed, "No debe marcar quantityConfirmed=true por el substring 'un' o fallo del LLM");
        assertTrue(replyQty.text().startsWith("Disculpa la confusión."),
                "Debe disculparse con calidez por la confusión previa: " + replyQty.text());
        assertTrue(replyQty.text().contains("Cargo Expreso"));

        // Simular que la sesión estuviera en ADDRESS y el cliente insista
        session.getCheckout().quantityConfirmed = true;
        session.setStep(CheckoutStep.ADDRESS);
        sessionStore.put(sessionId, session);

        BotReply replyAddr = salesEngine.process(new IncomingMessage(
                "smak", Channel.WHATSAPP, cid, "te pregunte si entregas con forza", null
        ));

        assertEquals(CheckoutStep.ADDRESS, replyAddr.step(), "No debe avanzar a PHONE");
        assertTrue(replyAddr.orderDraft().address == null || replyAddr.orderDraft().address.isBlank(),
                "NUNCA debe guardar 'te pregunte si entregas con forza' como dirección");
    }

    @Test
    @DisplayName("Imagen 3: 'Eres una ia' responde con identidad SMAK sin activar pitch de silla ni pedir nombre")
    void testIdentityQuestionEresUnaIaDoesNotTriggerProductPitch() {
        String cid = "5215565059006-img3";
        String sessionId = ChatSession.buildId("smak", Channel.WHATSAPP, cid);
        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        session.setSelectedSku(gamerChair.sku());
        session.setStep(CheckoutStep.IDLE);
        sessionStore.put(sessionId, session);

        BotReply reply = salesEngine.process(new IncomingMessage(
                "smak", Channel.WHATSAPP, cid, "Eres una ia", null
        ));

        assertEquals(CheckoutStep.IDLE, reply.step());
        assertNull(reply.product(), "No debe adjuntar producto para evitar enviar foto/pitch al preguntar si es IA");
        assertTrue(reply.text().contains("asesor virtual de SMAK"), reply.text());
        assertFalse(reply.text().toLowerCase().contains("nombre completo"), reply.text());
        assertFalse(reply.text().contains("*"));
    }

    @Test
    @DisplayName("Self-healing limpia nombre contaminado ('entregas con forza') guardado previamente en sesión")
    void testSelfHealingClearsPollutedDraftName() {
        String cid = "5215565059006-heal";
        String sessionId = ChatSession.buildId("smak", Channel.WHATSAPP, cid);

        ChatSession dirty = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        dirty.setSelectedSku(gamerChair.sku());
        CheckoutDraft draft = CheckoutDraft.start(gamerChair, 1, "SMAK-ORD-1012", true);
        draft.name = "entregas con forza";
        draft.recipientName = "entregas con forza";
        dirty.setCheckout(draft);
        dirty.setStep(CheckoutStep.ADDRESS);
        sessionStore.put(sessionId, dirty);

        BotReply reply = salesEngine.process(new IncomingMessage(
                "smak", Channel.WHATSAPP, cid, "entregas con forza?", null
        ));

        assertEquals(CheckoutStep.NAME, reply.step(), "Self-healing debe regresar al paso NAME");
        assertNull(reply.orderDraft().name, "Debe limpiar el nombre inválido de la sesión contaminada");
        assertTrue(reply.text().contains("Cargo Expreso"));
        assertTrue(reply.text().toLowerCase().contains("nombre completo"));
    }

    @Test
    @DisplayName("Intent FAQ_QUESTION del LLM en paso NAME conserva la respuesta de la IA en vez de sobrescribir con INVALID_NAME")
    void testAiNonDataIntentPreservesAiReplyDuringCheckout() {
        AiSalesAssistantPort mockAi = mock(AiSalesAssistantPort.class);
        when(botRuleRepo.findByTenantIdOrderByCreatedAtAsc("smak")).thenReturn(List.of());
        SalesEngineService engineWithMockAi = new SalesEngineService(
                tenantRepo, productRepo, orderRepo, sessionRepo, mockAi, botRuleRepo, null, null, null
        );

        String cid = "client-ai-intent";
        String sessionId = ChatSession.buildId("smak", Channel.WHATSAPP, cid);
        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        session.setSelectedSku(gamerChair.sku());
        session.setCheckout(CheckoutDraft.start(gamerChair, 1, "SMAK-ORD-1099", false));
        session.setStep(CheckoutStep.NAME);
        sessionStore.put(sessionId, session);

        when(mockAi.generateReply(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new AssistantDecision(
                        "Con gusto, aceptamos pago contra entrega o transferencia a BAC, Banpaís y Atlántida. ¿Me compartes tu nombre completo para apartar tu pedido?",
                        CheckoutStep.NAME,
                        gamerChair.sku(),
                        false,
                        false,
                        false,
                        false,
                        new DraftUpdate(gamerChair.sku(), 1, "entregas bac", null, null, null, null, null, null),
                        MessageIntent.FAQ_QUESTION
                ));

        BotReply reply = engineWithMockAi.process(new IncomingMessage(
                "smak", Channel.WHATSAPP, cid, "tienen cuenta bac?", null
        ));

        assertEquals(CheckoutStep.NAME, reply.step());
        assertTrue(reply.orderDraft().name == null || reply.orderDraft().name.isBlank());
        assertTrue(reply.text().contains("Banpaís"), "Debe conservar la respuesta inteligente del LLM: " + reply.text());
    }
}
