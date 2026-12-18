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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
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
        lenient().when(productRepo.findFreshBySku(eq("smak"), anyString())).thenAnswer(inv -> {
            String sku = inv.getArgument(1);
            return gamerChair.sku().equalsIgnoreCase(sku) ? Optional.of(gamerChair) : Optional.empty();
        });
        lenient().when(productRepo.findById(gamerChair.id())).thenReturn(Optional.of(gamerChair));
        lenient().when(productRepo.tryDecrementStock(anyString(), any(UUID.class), anyInt())).thenReturn(true);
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

    @Test
    @DisplayName("Media real ART0001: 'ver imagenes reales', 'Tienes foto de producto real', 'Pero real', 'Quiero verlas' y 'Tienes video?'")
    void testRealImagesAndVideoPhrasesAndFollowUpsFromFreshDb() {
        Product cachedArt0001 = new Product(
                UUID.randomUUID(), "smak", "ART0001",
                "Silla Gamer Smak - Giratoria 360º Reclinable", "Silla gamer ergonómica",
                new BigDecimal("4990"), new BigDecimal("3990"), 10,
                "65x65x125 cm", "130 kg", "Negro con Rosa", "Sillas Gamer",
                List.of("silla gamer", "gamer", "art0001"),
                List.of("https://res.cloudinary.com/lealtix-media/image/upload/catalog_0.jpg"),
                List.of(), // Simula caché Redis vieja sin fotos reales todavía
                null,
                true
        );
        Product freshDbArt0001 = new Product(
                cachedArt0001.id(), "smak", "ART0001",
                cachedArt0001.name(), cachedArt0001.description(),
                cachedArt0001.regularPrice(), cachedArt0001.salePrice(), 10,
                cachedArt0001.dimensions(), cachedArt0001.weightLimit(), cachedArt0001.colors(), cachedArt0001.category(),
                cachedArt0001.keywords(),
                cachedArt0001.images(),
                List.of(
                        "https://res.cloudinary.com/lealtix-media/image/upload/v1797367014/smak/products/real/real_art0001_0.jpg",
                        "https://res.cloudinary.com/lealtix-media/image/upload/v1797367062/smak/products/real/real_art0001_1.jpg"
                ),
                "https://res.cloudinary.com/lealtix-media/video/upload/v1797367594/smak/products/videos/video_art0001.mp4",
                true
        );
        Product noMediaDesk = new Product(
                UUID.randomUUID(), "smak", "SKM-NOREAL-02",
                "Escritorio Ejecutivo Negro", "Escritorio compacto",
                new BigDecimal("3500"), new BigDecimal("2990"), 6,
                "120x60 cm", "80 kg", "Negro", "Escritorios",
                List.of("escritorio", "ejecutivo"),
                List.of("https://res.cloudinary.com/lealtix-media/image/upload/desk_catalog.jpg"),
                List.of(),
                null,
                true
        );

        when(productRepo.findActiveByTenant("smak")).thenReturn(List.of(cachedArt0001, noMediaDesk));
        when(productRepo.findFreshBySku("smak", "ART0001")).thenReturn(Optional.of(freshDbArt0001));
        when(productRepo.findFreshBySku("smak", "SKM-NOREAL-02")).thenReturn(Optional.of(noMediaDesk));

        // A. Fallback determinista: 'ver imagenes reales' y 'Tienes foto de producto real' deben consultar ficha fresca DB y devolver las 2 fotos reales
        String cidFallback = "client-real-fallback-" + UUID.randomUUID();
        salesEngine.process(new IncomingMessage("smak", Channel.WHATSAPP, cidFallback, "Info de silla gamer", null));

        BotReply rVerReales = salesEngine.process(new IncomingMessage("smak", Channel.WHATSAPP, cidFallback, "ver imagenes reales", null));
        assertEquals(2, rVerReales.images().size(), "Debe devolver las 2 fotos reales frescas de BD");
        assertTrue(rVerReales.images().get(0).contains("real_art0001_0.jpg"));
        assertTrue(rVerReales.text().toLowerCase().contains("fotos reales"));

        BotReply rFotoProductoReal = salesEngine.process(new IncomingMessage("smak", Channel.WHATSAPP, cidFallback, "Tienes foto de producto real", null));
        assertEquals(2, rFotoProductoReal.images().size(), "Debe reconocer 'foto de producto real' y adjuntar fotos reales");
        assertTrue(rFotoProductoReal.images().get(1).contains("real_art0001_1.jpg"));

        BotReply rVideo = salesEngine.process(new IncomingMessage("smak", Channel.WHATSAPP, cidFallback, "Tienes video?", null));
        assertEquals("https://res.cloudinary.com/lealtix-media/video/upload/v1797367594/smak/products/videos/video_art0001.mp4",
                rVideo.videoUrl(), "Debe devolver el video real fresco de BD");
        assertTrue(rVideo.text().toLowerCase().contains("video real"));

        // B. Caso real reportado con respuesta del LLM: 'Tienes foto de producto real' -> 'Pero real' -> 'Quiero verlas'
        AiSalesAssistantPort mockAi = mock(AiSalesAssistantPort.class);
        when(botRuleRepo.findByTenantIdOrderByCreatedAtAsc("smak")).thenReturn(List.of());
        SalesEngineService engineWithAi = new SalesEngineService(
                tenantRepo, productRepo, orderRepo, sessionRepo, mockAi, botRuleRepo, null, null, null
        );

        String cidAi = "client-real-ai-" + UUID.randomUUID();
        ChatSession aiSession = new ChatSession(ChatSession.buildId("smak", Channel.WHATSAPP, cidAi), "smak", Channel.WHATSAPP);
        aiSession.setSelectedSku("ART0001");
        aiSession.addOfferedSku("ART0001");
        sessionStore.put(aiSession.getId(), aiSession);

        when(mockAi.generateReply(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(
                        new AssistantDecision(
                                "Con gusto te comparto fotos reales de Silla Gamer Smak - Giratoria 360º Reclinable. Tenemos 2 fotos reales disponibles para que las veas.",
                                CheckoutStep.IDLE, "ART0001", false, false, false, false, null, MessageIntent.FAQ_QUESTION
                        ),
                        new AssistantDecision(
                                "Con transparencia, te comento que tenemos 2 fotos reales disponibles de la Silla Gamer Smak - Giratoria 360º Reclinable.",
                                CheckoutStep.IDLE, "ART0001", false, false, false, false, null, MessageIntent.FAQ_QUESTION
                        ),
                        new AssistantDecision(
                                "Con gusto te comparto la foto de Silla Gamer Smak - Giratoria 360º Reclinable.",
                                CheckoutStep.IDLE, "ART0001", false, false, false, false, null, MessageIntent.FAQ_QUESTION
                        )
                );

        BotReply turn1 = engineWithAi.process(new IncomingMessage("smak", Channel.WHATSAPP, cidAi, "Tienes foto de producto real", null));
        assertEquals(2, turn1.images().size(), "Turno 1 debe enviar fotos reales aunque GPT no marque sendProductPhotos");
        assertTrue(turn1.images().get(0).contains("real_art0001_0.jpg"));
        assertFalse(turn1.text().contains("Tenemos 2 fotos reales disponibles"), "No debe dejar texto teaser redundante cuando ya envía las fotos: " + turn1.text());

        BotReply turn2 = engineWithAi.process(new IncomingMessage("smak", Channel.WHATSAPP, cidAi, "Pero real", null));
        assertEquals(2, turn2.images().size(), "Follow-up 'Pero real' debe enviar fotos reales");
        assertTrue(turn2.images().get(0).contains("real_art0001_0.jpg"));

        BotReply turn3 = engineWithAi.process(new IncomingMessage("smak", Channel.WHATSAPP, cidAi, "Quiero verlas", null));
        assertEquals(2, turn3.images().size(), "Follow-up 'Quiero verlas' debe enviar fotos reales y NO caer a foto de catálogo");
        assertTrue(turn3.images().get(0).contains("real_art0001_0.jpg"));

        // C. Producto SIN fotos reales ni video en BD -> responde claramente que no tiene y comparte foto de catálogo si existe
        String cidNoMedia = "client-no-media-" + UUID.randomUUID();
        salesEngine.process(new IncomingMessage("smak", Channel.WHATSAPP, cidNoMedia, "Info escritorio ejecutivo", null));

        BotReply noRealImgs = salesEngine.process(new IncomingMessage("smak", Channel.WHATSAPP, cidNoMedia, "Tienes imagenes reales?", null));
        assertTrue(noRealImgs.text().toLowerCase().contains("no contamos con fotos reales"));
        assertEquals(1, noRealImgs.images().size(), "Debe compartir la foto de catálogo como alternativa transparente");
        assertTrue(noRealImgs.images().get(0).contains("desk_catalog.jpg"));

        BotReply noVideo = salesEngine.process(new IncomingMessage("smak", Channel.WHATSAPP, cidNoMedia, "Tienes video?", null));
        assertNull(noVideo.videoUrl());
        assertTrue(noVideo.text().toLowerCase().contains("no contamos con video"));
    }

    @Test
    @DisplayName("Regla estricta de media: 'Cuanto' sobre anuncio ART0001 NO envía fotos reales ni oferta no pedida; 'mande foto' envía catálogo")
    void testUnrequestedRealMediaNeverSentAndCatalogIsDefault() {
        Product art0001 = new Product(
                UUID.randomUUID(), "smak", "ART0001",
                "Silla Gamer Smak - Giratoria 360º Reclinable", "Silla gamer ergonómica",
                new BigDecimal("2499"), new BigDecimal("1899"), 10,
                "130 x 52 cm", "130 kg", "Negro/Negro, Rosa/Blanco", "Sillas Gamer",
                List.of("silla gamer", "art0001"),
                List.of("https://res.cloudinary.com/lealtix-media/image/upload/catalog_0.jpg"),
                List.of(
                        "https://res.cloudinary.com/lealtix-media/image/upload/real_art0001_0.jpg",
                        "https://res.cloudinary.com/lealtix-media/image/upload/real_art0001_1.jpg"
                ),
                "https://res.cloudinary.com/lealtix-media/video/upload/video_art0001.mp4",
                true
        );
        when(productRepo.findActiveByTenant("smak")).thenReturn(List.of(art0001));
        when(productRepo.findFreshBySku("smak", "ART0001")).thenReturn(Optional.of(art0001));

        AiSalesAssistantPort mockAi = mock(AiSalesAssistantPort.class);
        when(botRuleRepo.findByTenantIdOrderByCreatedAtAsc("smak")).thenReturn(List.of());
        SalesEngineService engineWithAi = new SalesEngineService(
                tenantRepo, productRepo, orderRepo, sessionRepo, mockAi, botRuleRepo, null, null, null
        );

        String cid = "client-strict-media-" + UUID.randomUUID();
        when(mockAi.generateReply(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(
                        new AssistantDecision(
                                "La Silla Gamer Smak cuesta L.1,899. Está disponible en colores Negro/Negro y Rosa/Blanco. ¿Quieres que te envíe fotos reales y video del producto?",
                                CheckoutStep.IDLE, "ART0001", true, false, false, false, null, MessageIntent.FAQ_QUESTION
                        ),
                        new AssistantDecision(
                                "Con gusto te comparto la foto de Silla Gamer Smak - Giratoria 360º Reclinable.",
                                CheckoutStep.IDLE, "ART0001", true, false, false, false, null, MessageIntent.FAQ_QUESTION
                        ),
                        new AssistantDecision(
                                "Con gusto te comparto las fotos reales de Silla Gamer Smak - Giratoria 360º Reclinable.",
                                CheckoutStep.IDLE, "ART0001", true, false, false, false, null, MessageIntent.FAQ_QUESTION
                        )
                );

        // 1. Cliente envía foto de anuncio + "Cuanto" -> NO debe enviar fotos reales ni oferta no pedida
        BotReply priceReply = engineWithAi.process(new IncomingMessage(
                "smak", Channel.WHATSAPP, cid,
                "Quiero el producto con SKU ART0001 (Silla Gamer Smak). Mensaje del cliente: Cuanto", null
        ));
        assertTrue(priceReply.images().isEmpty(), "No debe enviar fotos reales ni reenviar anuncio cuando solo preguntó 'Cuanto': " + priceReply.images());
        assertNull(priceReply.videoUrl(), "No debe enviar video si no lo pidió");
        assertFalse(priceReply.text().toLowerCase().contains("fotos reales"),
                "Debe limpiar oferta no solicitada de fotos reales: " + priceReply.text());

        // 2. Cliente pide "Mande foto" (genérico) -> debe enviar foto de CATÁLOGO por defecto
        BotReply catalogPhotoReply = engineWithAi.process(new IncomingMessage(
                "smak", Channel.WHATSAPP, cid, "Mande foto", null
        ));
        assertEquals(1, catalogPhotoReply.images().size());
        assertTrue(catalogPhotoReply.images().get(0).contains("catalog_0.jpg"),
                "Por defecto debe mostrar imagen de catálogo: " + catalogPhotoReply.images());

        // 3. Cliente pide explícitamente "Tienes fotos reales?" -> ahora SÍ envía las 2 fotos reales
        BotReply realPhotoReply = engineWithAi.process(new IncomingMessage(
                "smak", Channel.WHATSAPP, cid, "Tienes fotos reales?", null
        ));
        assertEquals(2, realPhotoReply.images().size());
        assertTrue(realPhotoReply.images().get(0).contains("real_art0001_0.jpg"));
    }
}
