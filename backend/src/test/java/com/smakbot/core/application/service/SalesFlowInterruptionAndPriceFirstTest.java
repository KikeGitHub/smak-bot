package com.smakbot.core.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.application.engine.HondurasDeliveryPolicy;
import com.smakbot.core.domain.model.BotReply;
import com.smakbot.core.domain.model.Channel;
import com.smakbot.core.domain.model.ChatSession;
import com.smakbot.core.domain.model.CheckoutDraft;
import com.smakbot.core.domain.model.CheckoutStep;
import com.smakbot.core.domain.model.IncomingMessage;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.AiSalesAssistantPort;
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

class SalesFlowInterruptionAndPriceFirstTest {

    private Map<String, ChatSession> sessionStore;
    private SalesEngineService salesEngine;
    private Product gamerChair;

    @BeforeEach
    void setUp() {
        TenantRepositoryPort tenantRepo = mock(TenantRepositoryPort.class);
        ProductRepositoryPort productRepo = mock(ProductRepositoryPort.class);
        OrderRepositoryPort orderRepo = mock(OrderRepositoryPort.class);
        SpringDataBotRuleRepository botRuleRepo = mock(SpringDataBotRuleRepository.class);
        sessionStore = new ConcurrentHashMap<>();
        ChatSessionRepositoryPort sessionRepo = new ChatSessionRepositoryPort() {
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

        Tenant smakTenant = new Tenant("smak", "SMAK Muebles", "Honduras", "HNL", "+504 3306-2631", true);
        gamerChair = new Product(
                UUID.randomUUID(),
                "smak",
                "SKM-955-CA-NE",
                "Silla Gamer Smak - Giratoria 360° Reclinable",
                "Silla gamer ergonómica con soporte lumbar.",
                new BigDecimal("2200"),
                new BigDecimal("1899"),
                10,
                "65x65x125 cm",
                "130 kg",
                "Negro",
                "Sillas y Bancos",
                List.of("silla gamer", "silla", "gamer", "reclinable"),
                List.of("https://static.wixstatic.com/media/f6ccd1_test~mv2.png"),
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
        when(orderRepo.countByTenant("smak")).thenReturn(5L);
        when(orderRepo.existsByOrderNumber(any())).thenReturn(false);

        BotRuleEntity bestPriceRule = new BotRuleEntity();
        bestPriceRule.setId("rule-mejor-precio");
        bestPriceRule.setTenantId("smak");
        bestPriceRule.setName("Mejor Precio / Descuento por Volumen");
        bestPriceRule.setCategory("Precios");
        bestPriceRule.setType("FAQ");
        bestPriceRule.setEnabled(true);
        bestPriceRule.setTrainingPhrases(List.of("lo menos", "cuanto es lo menos", "descuento", "rebaja", "ultimo precio"));
        bestPriceRule.setResponse(
                "Los precios publicados en nuestro catálogo son fijos y finales para pedidos de hasta 4 piezas; no realizamos rebajas ni descuentos adicionales. Todos nuestros modelos incluyen envío gratis por Cargo Expreso y pago contra entrega en todo Honduras."
        );

        BotRuleEntity islandsRule = new BotRuleEntity();
        islandsRule.setId("rule-islands");
        islandsRule.setTenantId("smak");
        islandsRule.setName("Envíos a Islas de la Bahía");
        islandsRule.setCategory("Envíos y Entregas");
        islandsRule.setType("FAQ");
        islandsRule.setEnabled(true);
        islandsRule.setTrainingPhrases(List.of("envios a isla", "envios a islas", "roatan", "utila", "guanaja", "islas de la bahia"));
        islandsRule.setResponse(
                "Para Islas de la Bahía (Roatán, Útila y Guanaja) despachamos sin costo hasta el muelle de cabotaje de La Ceiba con transferencia previa; el cliente cubre el ferry."
        );

        when(botRuleRepo.findByTenantIdOrderByCreatedAtAsc("smak"))
                .thenReturn(List.of(bestPriceRule, islandsRule));

        AiSalesAssistantPort fallbackAssistant = new OpenAiSalesAssistantAdapter(
                "", "gpt-4.1-mini", "https://api.openai.com/v1", new ObjectMapper()
        );
        CheckoutPromptService promptService = new CheckoutPromptService(null);

        salesEngine = new SalesEngineService(
                tenantRepo, productRepo, orderRepo, sessionRepo, fallbackAssistant,
                botRuleRepo, null, null, promptService
        );
    }

    @Test
    @DisplayName("'cuanto es lo menos' lanza primero el precio real del producto y después la política sin descuentos, sin \\n literales ni oferta de RTN")
    void testCuantoEsLoMenosShowsPriceFirstAndNoLiteralNewlines() {
        String sessionId = "smak:WHATSAPP:test-price-first";
        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        session.setSelectedSku(gamerChair.sku());
        CheckoutDraft draft = CheckoutDraft.start(gamerChair, 1, "SMAK-ORD-1006", true);
        draft.name = "Adrian Garcia";
        draft.address = "city gym puerto cortes";
        draft.phone = "9876-5432";
        session.setCheckout(draft);
        session.setStep(CheckoutStep.CONFIRM);
        sessionStore.put(sessionId, session);

        BotReply reply = salesEngine.process(
                new IncomingMessage("smak", Channel.WHATSAPP, "test-price-first", "cuanto es lo menos", null, null)
        );

        String text = reply.text();
        assertFalse(text.contains("\\n"), "No debe contener \\n literales: " + text);
        assertFalse(text.toLowerCase().contains("rtn"), "No debe ofrecer factura con RTN proactivamente: " + text);

        int priceIdx = text.indexOf("1,899");
        int policyIdx = text.toLowerCase().indexOf("precios publicados");
        assertTrue(priceIdx >= 0, "Debe incluir el precio real L.1,899: " + text);
        assertTrue(policyIdx > priceIdx, "El precio debe aparecer ANTES de la política de no descuentos: " + text);
        assertEquals(CheckoutStep.CONFIRM, reply.step());
    }

    @Test
    @DisplayName("En paso NAME, preguntar 'Tienes envios a isla' NO guarda la pregunta como nombre, responde desde BD y retoma pidiendo nombre")
    void testSideQuestionDuringNameDoesNotPolluteNameAndResumes() {
        String sessionId = "smak:WHATSAPP:test-side-q";
        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        session.setSelectedSku(gamerChair.sku());
        session.setCheckout(CheckoutDraft.start(gamerChair, 1, "SMAK-ORD-1007", true));
        session.setStep(CheckoutStep.NAME);
        sessionStore.put(sessionId, session);

        BotReply reply = salesEngine.process(
                new IncomingMessage("smak", Channel.WHATSAPP, "test-side-q", "Tienes envios a isla", null, null)
        );

        ChatSession updated = sessionStore.get(sessionId);
        assertTrue(updated.getCheckout().name == null || updated.getCheckout().name.isBlank(),
                "No debe guardar la pregunta como nombre, pero guardó: " + updated.getCheckout().name);
        assertEquals(CheckoutStep.NAME, reply.step());
        assertTrue(reply.text().toLowerCase().contains("la ceiba") || reply.text().toLowerCase().contains("roatan"),
                "Debe responder con la política real de islas desde BD: " + reply.text());
        assertTrue(reply.text().toLowerCase().contains("nombre"),
                "Debe retomar pidiendo el nombre completo: " + reply.text());
    }

    @Test
    @DisplayName("En paso NAME, escribir 'Kiero 3' actualiza la cantidad a 3 sin romper el checkout y sigue pidiendo nombre")
    void testTypoQuantityUpdateDuringNamePreservesCheckout() {
        String sessionId = "smak:WHATSAPP:test-kiero-3";
        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        session.setSelectedSku(gamerChair.sku());
        session.setCheckout(CheckoutDraft.start(gamerChair, 1, "SMAK-ORD-1008", false));
        session.setStep(CheckoutStep.NAME);
        sessionStore.put(sessionId, session);

        BotReply reply = salesEngine.process(
                new IncomingMessage("smak", Channel.WHATSAPP, "test-kiero-3", "Kiero 3", null, null)
        );

        ChatSession updated = sessionStore.get(sessionId);
        assertNotNull(updated.getCheckout());
        assertEquals(3, updated.getCheckout().quantity);
        assertEquals(CheckoutStep.NAME, reply.step());
        assertTrue(reply.text().toLowerCase().contains("nombre"),
                "Debe continuar pidiendo el nombre completo: " + reply.text());
    }

    @Test
    @DisplayName("En paso NAME, escribir 'Ya no quiero' cancela el checkout limpiamente y vuelve a IDLE")
    void testAbandonCheckoutDuringNameReturnsToIdle() {
        String sessionId = "smak:WHATSAPP:test-abandon";
        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        session.setSelectedSku(gamerChair.sku());
        session.setCheckout(CheckoutDraft.start(gamerChair, 1, "SMAK-ORD-1009", true));
        session.setStep(CheckoutStep.NAME);
        sessionStore.put(sessionId, session);

        BotReply reply = salesEngine.process(
                new IncomingMessage("smak", Channel.WHATSAPP, "test-abandon", "Ya no quiero", null, null)
        );

        ChatSession updated = sessionStore.get(sessionId);
        assertNull(updated.getCheckout(), "El borrador debe limpiarse al desistir");
        assertEquals(CheckoutStep.IDLE, reply.step());
    }

    @Test
    @DisplayName("CheckoutPromptService y HondurasDeliveryPolicy convierten \\n literales en saltos de línea reales")
    void testLiteralNewlinesAreNormalized() {
        String raw = "Resumen:\\n- Producto: {producto}\\n\\nEscribe Confirmar.";
        String rendered = CheckoutPromptService.applyVariables(raw, Map.of("producto", "Silla Wynn"));
        assertFalse(rendered.contains("\\n"));
        assertTrue(rendered.contains("\n- Producto: Silla Wynn\n\n"));

        String sanitized = HondurasDeliveryPolicy.sanitizeCustomerReply("Hola\\nMundo");
        assertEquals("Hola\nMundo", sanitized);
    }

    @Test
    @DisplayName("Si en ADDRESS solo escribe calle y número ('Calle siempre viva 233'), pide ciudad/municipio y al recibirla combina ambas sin duplicar 'Dirección registrada'")
    void testAddressRequiresCityAndCombinesTwoTurnsCleanly() {
        String sessionId = "smak:WHATSAPP:test-addr-city";
        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        session.setSelectedSku(gamerChair.sku());
        CheckoutDraft draft = CheckoutDraft.start(gamerChair, 1, "SMAK-ORD-1010", true);
        draft.name = "Carlos Mendoza";
        session.setCheckout(draft);
        session.setStep(CheckoutStep.ADDRESS);
        sessionStore.put(sessionId, session);

        // 1. Solo calle y número -> NO avanza a PHONE, guarda referencia y pide ciudad/municipio
        BotReply r1 = salesEngine.process(
                new IncomingMessage("smak", Channel.WHATSAPP, "test-addr-city", "Calle siempre viva 233", null, null)
        );
        assertEquals(CheckoutStep.ADDRESS, r1.step(), "Debe permanecer en ADDRESS pidiendo ciudad/municipio");
        assertTrue(r1.text().toLowerCase().contains("ciudad") || r1.text().toLowerCase().contains("municipio"),
                "Debe pedir ciudad o municipio: " + r1.text());

        // 2. Cliente responde solo la ciudad -> combina ambas y avanza a PHONE sin duplicar 'Dirección registrada'
        BotReply r2 = salesEngine.process(
                new IncomingMessage("smak", Channel.WHATSAPP, "test-addr-city", "San Pedro Sula", null, null)
        );
        ChatSession updated = sessionStore.get(sessionId);
        assertEquals(CheckoutStep.PHONE, r2.step());
        assertEquals("Calle siempre viva 233, San Pedro Sula", updated.getCheckout().address);
        int firstReg = r2.text().toLowerCase().indexOf("dirección registrada");
        int secondReg = firstReg >= 0 ? r2.text().toLowerCase().indexOf("dirección registrada", firstReg + 1) : -1;
        assertEquals(-1, secondReg, "No debe repetir 'Dirección registrada' dos veces: " + r2.text());
    }

    @Test
    @DisplayName("Rechaza 'muestra imagenes' como nombre y acepta teléfonos de 8, 9, 10 u 11 dígitos sin exigir 8 + solo watsapp")
    void testRejectsMuestraImagenesAsNameAndFlexiblePhoneLength() {
        assertFalse(com.smakbot.core.application.engine.HondurasOrderValidator.isValidFullName("muestra imagenes"));
        assertFalse(com.smakbot.core.application.engine.HondurasOrderValidator.isValidFullName("ver fotos"));
        assertTrue(com.smakbot.core.application.engine.HondurasOrderValidator.isValidFullName("Julio Camejo"));

        // Teléfono: flexible en longitud (8, 9, 10, 11 dígitos), rechaza dígitos dispersos o secuencias triviales
        assertTrue(com.smakbot.core.application.engine.HondurasOrderValidator.isValidHondurasPhone("9800-8559"), "8 dígitos debe aceptarse");
        assertTrue(com.smakbot.core.application.engine.HondurasOrderValidator.isValidHondurasPhone("987654321"), "9 dígitos debe aceptarse");
        assertTrue(com.smakbot.core.application.engine.HondurasOrderValidator.isValidHondurasPhone("5512345678"), "10 dígitos debe aceptarse");
        assertTrue(com.smakbot.core.application.engine.HondurasOrderValidator.isValidHondurasPhone("+1 555 123 4567"), "11 dígitos internacional debe aceptarse");
        assertEquals("987654321", com.smakbot.core.application.engine.HondurasOrderValidator.normalizeAndValidatePhone("987654321").orElseThrow());
        assertEquals("5512345678", com.smakbot.core.application.engine.HondurasOrderValidator.normalizeAndValidatePhone("5512345678").orElseThrow());
        assertEquals("9800-8559", com.smakbot.core.application.engine.HondurasOrderValidator.normalizeAndValidatePhone("+504 9800-8559").orElseThrow());
        assertFalse(com.smakbot.core.application.engine.HondurasOrderValidator.isValidHondurasPhone("12345678"), "secuencia trivial 12345678 debe rechazarse");
        assertFalse(com.smakbot.core.application.engine.HondurasOrderValidator.isValidHondurasPhone("99999999"), "dígitos repetidos deben rechazarse");
        assertFalse(com.smakbot.core.application.engine.HondurasOrderValidator.isValidHondurasPhone("casa 22 tel 987654"), "dígitos dispersos no deben concatenarse");
        assertTrue(com.smakbot.core.application.engine.HondurasOrderValidator.isValidHondurasPhone("34534534 solo watsapp"));
        assertTrue(com.smakbot.core.application.engine.HondurasOrderValidator.isWhatsappOnlyMention("34534534 solo watsapp"));

        // En flujo real: 'quiero3' (pegado sin espacio) debe actualizar cantidad a 3
        String sessionId = "smak:WHATSAPP:test-quiero3";
        ChatSession session = new ChatSession(sessionId, "smak", Channel.WHATSAPP);
        session.setSelectedSku(gamerChair.sku());
        session.setCheckout(CheckoutDraft.start(gamerChair, 1, "SMAK-ORD-1011", false));
        session.setStep(CheckoutStep.NAME);
        sessionStore.put(sessionId, session);

        BotReply rQty = salesEngine.process(
                new IncomingMessage("smak", Channel.WHATSAPP, "test-quiero3", "quiero3", null, null)
        );
        assertEquals(3, sessionStore.get(sessionId).getCheckout().quantity);
        assertEquals(CheckoutStep.NAME, rQty.step());
    }

    @Test
    @DisplayName("Guardia anti-alucinación de precios corrige L.2,500 inventado a L.2,099 real de BD y respeta múltiplos/comparaciones reales")
    void testPriceHallucinationGuardReplacesInventedPriceWithRealDbPrice() {
        Product estanteria = new Product(
                UUID.randomUUID(),
                "smak", "ART0006", "Estantería de Madera Estructura de Hierro Organizador Multiusos",
                "Estantería 5 niveles", new BigDecimal("2999.00"), new BigDecimal("2099.00"),
                27, "120x30x180 cm", "80 kg", "Madera y Negro", "Estanterías",
                List.of("estanteria", "estante", "madera", "hierro"),
                List.of("https://example.com/estanteria.jpg"),
                true
        );
        List<Product> catalog = List.of(gamerChair, estanteria);

        // 1. Caso exacto reportado: GPT alucina L.2,500 cuando en BD cuesta L.2,099
        String hallucinated = "La Estantería de madera y hierro cuesta L.2,500. El precio es fijo y final.";
        String fixed = salesEngine.guardReplyPricesAgainstDb(hallucinated, estanteria, catalog, null);
        assertTrue(fixed.contains("L.2,099"), "Debe corregir L.2,500 a L.2,099: " + fixed);
        assertFalse(fixed.contains("2,500"), "No debe quedar el precio alucinado: " + fixed);

        // 2. Cotización real por 2 unidades (2 x 2,099 = 4,198) NO debe alterarse
        String multiUnit = "Por 2 unidades el total es L.4,198 (L.2,099 cada una).";
        assertEquals(multiUnit, salesEngine.guardReplyPricesAgainstDb(multiUnit, estanteria, catalog, null));

        // 3. Comparación con otro producto real del catálogo (Silla Gamer L.1,899) NO debe alterarse
        String comparison = "La Silla Gamer Smak cuesta L.1,899 y la Estantería cuesta L.2,099.";
        assertEquals(comparison, salesEngine.guardReplyPricesAgainstDb(comparison, estanteria, catalog, null));
    }

    @Test
    @DisplayName("Entrega unificada 1 a 3 días hábiles, medidas en pulgadas, pesos en libras y rechazo de 'en pulgadas' como nombre")
    void testDelivery1To3DaysHondurasUnitsAndNameGuard() {
        // 1. Entrega unificada 1 a 3 días hábiles sin importar ciudad
        assertEquals("entre 1 y 3 días hábiles",
                com.smakbot.core.application.engine.HondurasDeliveryPolicy.estimateDeliveryWindow("San Pedro Sula"));
        assertEquals("entre 1 y 3 días hábiles",
                com.smakbot.core.application.engine.HondurasDeliveryPolicy.estimateDeliveryWindow("Puerto Cortés"));
        String sanitized = com.smakbot.core.application.engine.HondurasDeliveryPolicy
                .sanitizeCustomerReply("El envío tarda de 1 a 4 días hábiles.");
        assertTrue(sanitized.contains("1 a 3 días hábiles"), "Debe normalizar 1 a 4 días -> 1 a 3 días hábiles: " + sanitized);

        // 2. Medidas en pulgadas y pesos en libras
        String dims = com.smakbot.core.application.engine.HondurasDeliveryPolicy.formatDimensionsForHonduras("180 x 120 x 30 cm");
        assertTrue(dims.contains("pulgadas") && !dims.contains("cm"), "Debe convertir cm a pulgadas: " + dims);
        String weight = com.smakbot.core.application.engine.HondurasDeliveryPolicy.formatWeightForHonduras("80 kilogramos");
        assertTrue(weight.contains("176 libras"), "Debe convertir 80 kg a 176 libras: " + weight);

        // 3. 'en pulgadas' NUNCA debe aceptarse como nombre
        assertFalse(com.smakbot.core.application.engine.HondurasOrderValidator.isValidFullName("en pulgadas"));
        assertFalse(com.smakbot.core.application.engine.HondurasOrderValidator.isValidFullName("en libras"));
        assertFalse(com.smakbot.core.application.engine.HondurasOrderValidator.isValidFullName("de madera"));
        assertTrue(com.smakbot.core.application.engine.HondurasOrderValidator.isValidFullName("Carlos Mendoza"));
    }

    @Test
    @DisplayName("Si el producto (incluso Kit/Set) solo tiene stock 2 y el cliente pide 'quiero 3', avisa stock insuficiente antes de escalar a mayoreo")
    void testInsufficientStockCheckedBeforeWholesaleHandover() {
        Product kitBancos = new Product(
                UUID.randomUUID(),
                "smak",
                "SKM-972-NE-4",
                "Kit de 4 Bancos Taburete Tolix con Respaldo Smak - Negro",
                "Kit de 4 bancos",
                new BigDecimal("4800"),
                new BigDecimal("3990"),
                2,
                "100x40x40 cm",
                "150 kg",
                "Negro",
                "Sillas y Bancos",
                List.of("kit", "bancos", "taburete", "tolix"),
                List.of("https://example.com/kit.jpg"),
                true
        );

        TenantRepositoryPort tenantRepo = mock(TenantRepositoryPort.class);
        ProductRepositoryPort productRepo = mock(ProductRepositoryPort.class);
        OrderRepositoryPort orderRepo = mock(OrderRepositoryPort.class);
        SpringDataBotRuleRepository botRuleRepo = mock(SpringDataBotRuleRepository.class);
        Map<String, ChatSession> localStore = new ConcurrentHashMap<>();
        ChatSessionRepositoryPort localSessionRepo = new ChatSessionRepositoryPort() {
            @Override public Optional<ChatSession> findById(String id) { return Optional.ofNullable(localStore.get(id)); }
            @Override public ChatSession save(ChatSession s) { localStore.put(s.getId(), s); return s; }
            @Override public void deleteById(String id) { localStore.remove(id); }
        };
        when(tenantRepo.findById("smak")).thenReturn(Optional.of(new Tenant("smak", "SMAK Muebles", "Honduras", "HNL", "+504 3306-2631", true)));
        when(productRepo.findActiveByTenant("smak")).thenReturn(List.of(kitBancos));
        when(productRepo.findFreshBySku("smak", "SKM-972-NE-4")).thenReturn(Optional.of(kitBancos));
        when(botRuleRepo.findByTenantIdOrderByCreatedAtAsc("smak")).thenReturn(List.of());

        SalesEngineService localEngine = new SalesEngineService(
                tenantRepo, productRepo, orderRepo, localSessionRepo, mock(AiSalesAssistantPort.class),
                botRuleRepo, null, null, new CheckoutPromptService(null)
        );

        String sid = "smak:WHATSAPP:test-stock-kit";
        ChatSession s = new ChatSession(sid, "smak", Channel.WHATSAPP);
        s.setSelectedSku(kitBancos.sku());
        s.setStep(CheckoutStep.IDLE);
        localStore.put(sid, s);

        BotReply reply = localEngine.process(new IncomingMessage("smak", Channel.WHATSAPP, "test-stock-kit", "quiero 3", null, null));
        assertNotEquals(CheckoutStep.HUMAN, reply.step(), "NO debe escalar a mayoreo si no hay stock suficiente: " + reply.text());
        assertTrue(reply.text().contains("2 unidades disponibles"), "Debe avisar que solo quedan 2 unidades disponibles: " + reply.text());
        assertFalse(reply.text().toLowerCase().contains("mayoreo"), "No debe mencionar especialista de mayoreo: " + reply.text());
    }

    @Test
    @DisplayName("4 puntos estructurales Adrian: exploración sin pedir nombre, fotos reales en 2 turnos ('de la miles'), consulta '5 piezas? Cuanto?' sin bloquear en HUMAN y preventivo en confirmación + rechazo de 1234567890")
    void testFourStructuralPointsExplorationRealPhotosWholesaleInquiryAndPreventive() {
        // 1. Teléfono secuencial 1234567890 rechazado
        assertFalse(com.smakbot.core.application.engine.HondurasOrderValidator.isValidHondurasPhone("1234567890"),
                "Debe rechazar número secuencial de prueba 1234567890");
        assertFalse(com.smakbot.core.application.engine.HondurasOrderValidator.isValidHondurasPhone("0123456789"));
        assertFalse(com.smakbot.core.application.engine.HondurasOrderValidator.isValidHondurasPhone("9876543210"));

        // 2. Plantilla FINAL_CONFIRMATION incluye el aviso preventivo oficial de Cargo Expreso y efectivo listo
        CheckoutPromptService promptSvc = new CheckoutPromptService(null);
        String finalTemplate = promptSvc.resolveTemplate("smak", CheckoutPromptService.FINAL_CONFIRMATION);
        assertTrue(finalTemplate.toLowerCase().contains("aproximado") && finalTemplate.toLowerCase().contains("ruta de cargo expreso"),
                "El preventivo debe aclarar que el tiempo depende de la ruta de Cargo Expreso: " + finalTemplate);
        assertTrue(finalTemplate.toLowerCase().contains("pendiente de tu teléfono") && finalTemplate.toLowerCase().contains("efectivo listo"),
                "El preventivo debe pedir estar atento al teléfono y tener el efectivo listo: " + finalTemplate);

        // Configurar catálogo con Silla Gamer y Silla Miles (con foto de catálogo Wix y foto REAL de bodega distinta)
        Product milesChair = new Product(
                UUID.randomUUID(),
                "smak",
                "ART0005",
                "Silla con Apoya Pies Miles Premium Smak",
                "Silla ejecutiva ergonómica con apoyapiés.",
                new BigDecimal("3500"),
                new BigDecimal("2599"),
                8,
                "65x65x120 cm",
                "130 kg",
                "Negro",
                "Sillas",
                List.of("silla", "miles", "ejecutiva", "oficina"),
                List.of(
                        "https://static.wixstatic.com/media/catalog_miles_1.png",
                        "https://static.wixstatic.com/media/catalog_miles_2.png"
                ),
                List.of("https://res.cloudinary.com/lealtix-media/image/upload/v1797963301/smak/products/real/real_art0005_0.jpg"),
                null,
                true
        );

        TenantRepositoryPort tenantRepo = mock(TenantRepositoryPort.class);
        ProductRepositoryPort productRepo = mock(ProductRepositoryPort.class);
        OrderRepositoryPort orderRepo = mock(OrderRepositoryPort.class);
        SpringDataBotRuleRepository botRuleRepo = mock(SpringDataBotRuleRepository.class);
        AiSalesAssistantPort mockAi = mock(AiSalesAssistantPort.class);
        Map<String, ChatSession> localStore = new ConcurrentHashMap<>();
        ChatSessionRepositoryPort localSessionRepo = new ChatSessionRepositoryPort() {
            @Override public Optional<ChatSession> findById(String id) { return Optional.ofNullable(localStore.get(id)); }
            @Override public ChatSession save(ChatSession s) { localStore.put(s.getId(), s); return s; }
            @Override public void deleteById(String id) { localStore.remove(id); }
        };

        Tenant smakTenant = new Tenant("smak", "SMAK Muebles", "Honduras", "HNL", "+504 3306-2631", true);
        when(tenantRepo.findById("smak")).thenReturn(Optional.of(smakTenant));
        when(productRepo.findActiveByTenant("smak")).thenReturn(List.of(gamerChair, milesChair));
        when(productRepo.findFreshBySku("smak", gamerChair.sku())).thenReturn(Optional.of(gamerChair));
        when(productRepo.findFreshBySku("smak", "ART0005")).thenReturn(Optional.of(milesChair));
        when(botRuleRepo.findByTenantIdOrderByCreatedAtAsc("smak")).thenReturn(List.of());
        when(orderRepo.countByTenant("smak")).thenReturn(20L);
        when(orderRepo.existsByOrderNumber(any())).thenReturn(false);

        SalesEngineService engine = new SalesEngineService(
                tenantRepo, productRepo, orderRepo, localSessionRepo, mockAi,
                botRuleRepo, null, null, promptSvc
        );

        String cid = "adrian-e2e-test";
        String sid = ChatSession.buildId("smak", Channel.WHATSAPP, cid);
        ChatSession session = new ChatSession(sid, "smak", Channel.WHATSAPP);
        session.setSelectedSku(gamerChair.sku());
        session.setCheckout(CheckoutDraft.start(gamerChair, 1, "SMAK-ORD-1021", false));
        session.setStep(CheckoutStep.NAME);
        localStore.put(sid, session);

        // 3. Punto 3: "tienes 5 piezas? Cuanto?" es consulta informativa, NO pedido confirmado de mayoreo -> NO bloquea en HUMAN ni altera draft.quantity a 5 (incluso si GPT devuelve nextStep=NAME)
        when(mockAi.generateReply(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new AiSalesAssistantPort.AssistantDecision(
                        "Sí, tenemos stock para 5 piezas.",
                        CheckoutStep.NAME,
                        gamerChair.sku(),
                        false, false, false, false,
                        new AiSalesAssistantPort.DraftUpdate(gamerChair.sku(), 5, null, null, null, null, null, null, null, null),
                        AiSalesAssistantPort.MessageIntent.SIDE_QUESTION_IN_CHECKOUT
                ));

        BotReply r5 = engine.process(new IncomingMessage("smak", Channel.WHATSAPP, cid, "tienes 5 piezas? Cuanto?", null, null));
        assertNotEquals(CheckoutStep.HUMAN, r5.step(), "Una pregunta sobre 5 piezas NO debe bloquear la sesión en HUMAN: " + r5.text());
        assertFalse(r5.human(), "No debe activar modo humano ante una simple pregunta");
        assertTrue(r5.text().contains("1,899"), "Debe responder el precio unitario real: " + r5.text());
        assertTrue(r5.text().contains("3306-2631"), "Debe informar el contacto de especialista de mayoreo como opción: " + r5.text());
        assertEquals(1, localStore.get(sid).getCheckout().quantity, "No debe contaminar la cantidad del borrador con 5");

        // 4. Punto 1: Estando en NAME sin datos personales capturados, preguntar por otras opciones de silla sale a IDLE sin repetir "¿cuál es tu nombre completo?"
        when(mockAi.generateReply(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new AiSalesAssistantPort.AssistantDecision(
                        "Claro, además de la Silla Gamer tenemos la Silla con Apoya Pies Miles Premium Smak en L.2,599.\n\nPara apartar tu silla, ¿cuál es tu nombre completo (nombre y apellido)?",
                        CheckoutStep.NAME,
                        gamerChair.sku(),
                        false, false, false, false,
                        null,
                        AiSalesAssistantPort.MessageIntent.SIDE_QUESTION_IN_CHECKOUT
                ));

        BotReply rExplore = engine.process(new IncomingMessage("smak", Channel.WHATSAPP, cid, "y tienes alguna otra opcion de silla", null, null));
        assertEquals(CheckoutStep.IDLE, rExplore.step(), "Exploración sin datos personales debe regresar a IDLE");
        assertNull(localStore.get(sid).getCheckout(), "Debe limpiar el borrador prematuro mientras el cliente explora opciones");
        assertFalse(rExplore.text().toLowerCase().contains("nombre completo"),
                "NO debe acosar pidiendo nombre completo durante exploración: " + rExplore.text());

        // 5. Punto 1b: "me enseñas una foto de esas" adjunta fotos de catálogo de TODAS las sillas disponibles (Gamer + Miles) sin pedir nombre
        when(mockAi.generateReply(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new AiSalesAssistantPort.AssistantDecision(
                        "Con gusto te comparto las fotos de nuestras sillas disponibles.",
                        CheckoutStep.IDLE,
                        gamerChair.sku(),
                        true, false, false, false,
                        null,
                        AiSalesAssistantPort.MessageIntent.FAQ_QUESTION
                ));

        BotReply rMultiPhotos = engine.process(new IncomingMessage("smak", Channel.WHATSAPP, cid, "me enseñas una foto de esas", null, null));
        assertEquals(CheckoutStep.IDLE, rMultiPhotos.step());
        assertEquals(2, rMultiPhotos.images().size(), "Debe adjuntar 1 foto de cada silla disponible: " + rMultiPhotos.images());

        // 6. Punto 2: Turno 1 "¿tienes fotos reales de alguna?" -> Turno 2 "de la miles" -> DEBE adjuntar realImages de Miles y NUNCA flyers Wix
        when(mockAi.generateReply(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(
                        new AiSalesAssistantPort.AssistantDecision(
                                "Sí, contamos con fotos reales. ¿De cuál modelo te gustaría ver la foto real?",
                                CheckoutStep.IDLE,
                                null,
                                false, false, false, false,
                                null,
                                AiSalesAssistantPort.MessageIntent.FAQ_QUESTION
                        ),
                        new AiSalesAssistantPort.AssistantDecision(
                                "Sí, tengo fotos reales de la Silla con Apoya Pies Miles Premium Smak. Te las comparto para que veas cómo luce en físico.",
                                CheckoutStep.NAME,
                                "ART0005",
                                true, true, false, false,
                                null,
                                AiSalesAssistantPort.MessageIntent.FAQ_QUESTION
                        )
                );

        BotReply rAskReal = engine.process(new IncomingMessage("smak", Channel.WHATSAPP, cid, "tienes fotos reales de alguna?", null, null));
        assertEquals(CheckoutStep.IDLE, rAskReal.step());

        BotReply rMilesReal = engine.process(new IncomingMessage("smak", Channel.WHATSAPP, cid, "de la miles", null, null));
        assertEquals(CheckoutStep.IDLE, rMilesReal.step(), "Seleccionar modelo para ver foto real debe mantenerse en IDLE sin pedir nombre");
        assertFalse(rMilesReal.text().toLowerCase().contains("nombre completo"),
                "No debe pedir nombre completo al mostrar fotos reales: " + rMilesReal.text());
        assertEquals(1, rMilesReal.images().size(), "Debe enviar exactamente la foto REAL de Miles (no las 2 de catálogo Wix)");
        assertTrue(rMilesReal.images().get(0).contains("real_art0005_0.jpg"),
                "La URL adjunta DEBE ser real_images de Cloudinary y NUNCA wixstatic: " + rMilesReal.images());
    }

    @Test
    @DisplayName("Multi-producto fotos reales ('ver fotos reales de sillas') envía SOLO modelos con realImages, con nombre de modelo en caption, y separa viñetas de la pregunta con \\n\\n")
    void testMultiProductRealPhotosAndNewlineFormatting() {
        // 1. Formato de saltos de línea: viñetas seguidas de pregunta inline o con un solo \n deben quedar con \n\n
        String glued = "Estas son las sillas disponibles:\n- Silla Miles (Negro)\n- Silla Wynn (Gris) ¿De cuál te gustaría ver la foto real primero?";
        String formatted = HondurasDeliveryPolicy.sanitizeCustomerReply(glued);
        assertTrue(formatted.contains("- Silla Wynn (Gris)\n\n¿De cuál te gustaría ver la foto real primero?"),
                "Debe separar con doble salto de línea la pregunta de cierre tras la lista: " + formatted);

        // 2. Catálogo con 2 sillas CON fotos reales y 1 silla SIN fotos reales
        Product gamerWithReal = new Product(
                UUID.randomUUID(), "smak", "ART0001",
                "Silla Gamer Smak - Giratoria 360° Reclinable", "Silla gamer",
                new BigDecimal("2200"), new BigDecimal("1899"), 10,
                "65x65x125 cm", "130 kg", "Negro", "Sillas",
                List.of("silla", "gamer"),
                List.of("https://static.wixstatic.com/media/catalog_gamer.png"),
                List.of("https://res.cloudinary.com/lealtix-media/image/upload/real_art0001_0.jpg"),
                null, true
        );
        Product milesWithReal = new Product(
                UUID.randomUUID(), "smak", "ART0005",
                "Silla con Apoya Pies Miles Premium Smak", "Silla Miles",
                new BigDecimal("3500"), new BigDecimal("2399"), 8,
                "65x65x120 cm", "130 kg", "Negro", "Sillas",
                List.of("silla", "miles"),
                List.of("https://static.wixstatic.com/media/catalog_miles.png"),
                List.of("https://res.cloudinary.com/lealtix-media/image/upload/real_art0005_0.jpg"),
                null, true
        );
        Product ezriWithoutReal = new Product(
                UUID.randomUUID(), "smak", "SKM-935-NE",
                "Silla Ejecutiva Ezri Smak Office", "Silla Ezri",
                new BigDecimal("2500"), new BigDecimal("1999"), 5,
                "60x60x115 cm", "120 kg", "Negro", "Sillas",
                List.of("silla", "ezri"),
                List.of("https://static.wixstatic.com/media/catalog_ezri.png"),
                List.of(),
                null, true
        );

        TenantRepositoryPort tenantRepo = mock(TenantRepositoryPort.class);
        ProductRepositoryPort productRepo = mock(ProductRepositoryPort.class);
        OrderRepositoryPort orderRepo = mock(OrderRepositoryPort.class);
        SpringDataBotRuleRepository botRuleRepo = mock(SpringDataBotRuleRepository.class);
        AiSalesAssistantPort mockAi = mock(AiSalesAssistantPort.class);
        Map<String, ChatSession> localStore = new ConcurrentHashMap<>();
        ChatSessionRepositoryPort localSessionRepo = new ChatSessionRepositoryPort() {
            @Override public Optional<ChatSession> findById(String id) { return Optional.ofNullable(localStore.get(id)); }
            @Override public ChatSession save(ChatSession s) { localStore.put(s.getId(), s); return s; }
            @Override public void deleteById(String id) { localStore.remove(id); }
        };

        when(tenantRepo.findById("smak")).thenReturn(Optional.of(new Tenant("smak", "SMAK Muebles", "Honduras", "HNL", "+504 3306-2631", true)));
        when(productRepo.findActiveByTenant("smak")).thenReturn(List.of(gamerWithReal, milesWithReal, ezriWithoutReal));
        when(productRepo.findFreshBySku("smak", "ART0001")).thenReturn(Optional.of(gamerWithReal));
        when(productRepo.findFreshBySku("smak", "ART0005")).thenReturn(Optional.of(milesWithReal));
        when(productRepo.findFreshBySku("smak", "SKM-935-NE")).thenReturn(Optional.of(ezriWithoutReal));
        when(botRuleRepo.findByTenantIdOrderByCreatedAtAsc("smak")).thenReturn(List.of());
        when(mockAi.generateReply(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new AiSalesAssistantPort.AssistantDecision(
                        "Estas son las sillas con fotos reales.",
                        CheckoutStep.IDLE, null, false, false, false, false, null,
                        AiSalesAssistantPort.MessageIntent.FAQ_QUESTION
                ));

        SalesEngineService engine = new SalesEngineService(
                tenantRepo, productRepo, orderRepo, localSessionRepo, mockAi,
                botRuleRepo, null, null, new CheckoutPromptService(null)
        );

        BotReply r = engine.process(new IncomingMessage("smak", Channel.WHATSAPP, "multi-real-chairs", "ver fotos reales de sillas", null, null));
        assertEquals(CheckoutStep.IDLE, r.step());
        assertEquals(2, r.images().size(), "Debe enviar SOLO las 2 sillas que SÍ tienen fotos reales (excluir Ezri sin fotos reales): " + r.images());
        assertTrue(r.images().stream().noneMatch(url -> url.contains("wixstatic")), "NUNCA debe enviar fotos de catálogo Wix cuando pidieron fotos reales: " + r.images());
        assertEquals(2, r.imageCaptions().size(), "Cada foto real debe llevar su caption con el nombre del modelo");
        assertTrue(r.imageCaptions().get(0).contains("Silla Gamer Smak"));
        assertTrue(r.imageCaptions().get(1).contains("Silla con Apoya Pies Miles Premium Smak"));
        assertFalse(r.text().contains("Ezri"), "No debe listar modelos sin fotos reales: " + r.text());
        assertTrue(r.text().contains("\n\n¿Cuál modelo te gustaría cotizar o apartar?"), "La pregunta final debe ir separada con doble salto de línea: " + r.text());
    }
}
