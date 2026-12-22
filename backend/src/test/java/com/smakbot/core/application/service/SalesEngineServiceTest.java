package com.smakbot.core.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.application.engine.HondurasDeliveryPolicy;
import com.smakbot.core.domain.model.*;
import com.smakbot.core.domain.ports.out.*;
import com.smakbot.core.infrastructure.adapter.out.openai.OpenAiSalesAssistantAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SalesEngineServiceTest {

    @Mock
    private TenantRepositoryPort tenantRepo;
    @Mock
    private ProductRepositoryPort productRepo;
    @Mock
    private OrderRepositoryPort orderRepo;
    @Mock
    private ChatSessionRepositoryPort sessionRepo;

    private SalesEngineService salesEngine;
    private AiSalesAssistantPort aiAssistant;

    private Tenant testTenant;
    private Product wynnChair;
    private Map<String, ChatSession> sessionStore;

    @BeforeEach
    void setUp() {
        aiAssistant = new OpenAiSalesAssistantAdapter("", "gpt-4o-mini", "https://api.openai.com/v1", new ObjectMapper());
        salesEngine = new SalesEngineService(tenantRepo, productRepo, orderRepo, sessionRepo, aiAssistant);

        testTenant = new Tenant(
                "tenant-hn-muebles",
                "Muebles Elegancia HN",
                "HN",
                "L.",
                "+504 9999-0000",
                true,
                "Venta en línea de muebles en Honduras",
                "Asesor experto en muebles y sillas ergonómicas en Honduras.",
                "Atiende consultas de muebles, sillas, envíos por Cargo Expreso y pedidos en Honduras.",
                "SMAK-ORD"
        );

        wynnChair = new Product(
                UUID.randomUUID(),
                "tenant-hn-muebles",
                "SKM-956-CA-NE",
                "Silla Ergonómica Wynn con Cabecera",
                "Silla ejecutiva de alto rendimiento con soporte lumbar ajustable 3D",
                new BigDecimal("3400.00"),
                new BigDecimal("2950.00"),
                18,
                "65 x 65 x 115-125 cm",
                "150 kg",
                "Negro carbón, Gris ceniza",
                "sillas-ergonomicas",
                List.of("silla", "ergonomica", "wynn", "oficina"),
                List.of("https://images.unsplash.com/photo-1580481077195-c22ae2499175"),
                true
        );

        Product deskProduct = new Product(
                UUID.randomUUID(),
                "tenant-hn-muebles",
                "SKM-412-ES-RO",
                "Escritorio Ejecutivo Industrial L-Shape",
                "Escritorio esquinero de madera tratada con estructura de acero",
                new BigDecimal("4200.00"),
                new BigDecimal("3450.00"),
                10,
                "140 x 120 x 75 cm",
                "120 kg",
                "Roble oscuro y negro mate",
                "escritorios",
                List.of("escritorio", "industrial", "mesa", "oficina"),
                List.of("https://images.unsplash.com/photo-1518455027359-f3f8164ba6bd"),
                true
        );

        Product gamerChair = new Product(
                UUID.randomUUID(),
                "tenant-hn-muebles",
                "SKM-955-CA-NE",
                "Silla Gamer Rom CA Negro/Negro",
                "Silla gamer reclinable 135 grados con soporte de acero",
                new BigDecimal("3600.00"),
                new BigDecimal("3190.00"),
                20,
                "130 x 52 cm",
                "160 kg",
                "Rosa con Blanco y Negra",
                "Sillas y Bancos",
                List.of("silla gamer", "gamer", "rom", "sia gamer", "cia gamer", "asiento gamer", "butaca gamer", "skm-955-ca-ne", "955"),
                List.of("https://images.unsplash.com/photo-1598550476439-6847785fcea6"),
                true
        );

        Product milesChair = new Product(
                UUID.randomUUID(),
                "tenant-hn-muebles",
                "SKM-959-CA-NE",
                "Sillón Ejecutivo Miles Marrón con Apoyapiés",
                "Sillón ejecutivo reclinable con apoyapiés integrado y base cromada",
                new BigDecimal("3800.00"),
                new BigDecimal("3390.00"),
                15,
                "110 x 55 cm",
                "160 kg",
                "Negro y Café",
                "Sillas y Bancos",
                List.of("silla ejecutiva", "sillon", "miles", "sia ejecutiva", "cia ejecutiva", "sillon ejecutivo", "oficina", "skm-959-ca-ne", "959"),
                List.of("https://images.unsplash.com/photo-1505797149-43b0069ec26b"),
                true
        );

        Product sinkProduct = new Product(
                UUID.randomUUID(),
                "tenant-hn-muebles",
                "ZGB-148-NM",
                "Pileta de Cocina Multifuncional Negro Mate Savadir",
                "Pileta de acero nano negro mate con accesorios incluidos",
                new BigDecimal("4600.00"),
                new BigDecimal("3990.00"),
                25,
                "75 x 45 cm",
                "Acero inoxidable 304",
                "Negro mate",
                "Cocina y Baño",
                List.of("pileta", "lavatrastos", "fregadero", "lavaplato", "lavaplatos", "fregador", "tarja", "poceta", "savadir", "zgb-148", "148"),
                List.of("https://images.unsplash.com/photo-1584622650111-993a426fbf0a"),
                true
        );

        sessionStore = new HashMap<>();

        lenient().when(tenantRepo.findById("tenant-hn-muebles")).thenReturn(Optional.of(testTenant));
        List<Product> activeList = List.of(wynnChair, deskProduct, gamerChair, milesChair, sinkProduct);
        lenient().when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(activeList);
        lenient().when(productRepo.findFreshBySku(eq("tenant-hn-muebles"), anyString())).thenAnswer(inv -> {
            String sku = inv.getArgument(1);
            return productRepo.findActiveByTenant("tenant-hn-muebles").stream()
                    .filter(p -> p.sku().equalsIgnoreCase(sku))
                    .findFirst();
        });
        lenient().when(productRepo.findById(any(UUID.class))).thenAnswer(inv -> {
            UUID id = inv.getArgument(0);
            return productRepo.findActiveByTenant("tenant-hn-muebles").stream()
                    .filter(p -> id.equals(p.id()))
                    .findFirst();
        });
        lenient().when(productRepo.tryDecrementStock(anyString(), any(UUID.class), anyInt())).thenReturn(true);

        lenient().when(sessionRepo.findById(anyString())).thenAnswer(inv -> {
            String id = inv.getArgument(0);
            return Optional.ofNullable(sessionStore.get(id));
        });
        lenient().when(sessionRepo.save(any(ChatSession.class))).thenAnswer(inv -> {
            ChatSession s = inv.getArgument(0);
            sessionStore.put(s.getId(), s);
            return s;
        });
        lenient().doAnswer(inv -> {
            String id = inv.getArgument(0);
            sessionStore.remove(id);
            return null;
        }).when(sessionRepo).deleteById(anyString());

        lenient().when(orderRepo.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("Debe responder a saludo inicial y presentar opciones del catálogo")
    void testGreeting() {
        IncomingMessage msg = new IncomingMessage(
                "tenant-hn-muebles",
                Channel.WEB,
                "sess-001",
                "¡Hola! buenas tardes",
                null
        );

        BotReply reply = salesEngine.process(msg);

        assertNotNull(reply);
        assertNotNull(reply.text());
        assertTrue(reply.text().contains("Hola") || reply.text().contains("¡Hola!") || reply.text().contains("Bienvenido") || reply.text().contains("Muebles"),
                "Debe saludar cortésmente");
        assertEquals(CheckoutStep.IDLE, reply.step());
    }

    @Test
    @DisplayName("Debe informar precio de producto cuando se consulta por SKU o nombre")
    void testPriceInquiry() {
        IncomingMessage msg = new IncomingMessage(
                "tenant-hn-muebles",
                Channel.WEB,
                "sess-002",
                "¿Cuánto cuesta la silla Wynn?",
                null
        );

        BotReply reply = salesEngine.process(msg);

        assertNotNull(reply);
        assertTrue(reply.text().contains("2,950") || reply.text().contains("L."),
                "Debe mencionar el precio de venta en Lempiras");
    }

    @Test
    @DisplayName("Debe responder sobre envíos y política de Cargo Expreso a Honduras")
    void testShippingPolicy() {
        IncomingMessage msg = new IncomingMessage(
                "tenant-hn-muebles",
                Channel.WEB,
                "sess-003",
                "¿Hacen envíos a San Pedro Sula y cuánto tardan?",
                null
        );

        BotReply reply = salesEngine.process(msg);

        assertNotNull(reply);
        assertTrue(reply.text().contains("Cargo Expreso"),
                "Debe explicar la logística de Cargo Expreso para Honduras");
    }

    @Test
    @DisplayName("Flujo Completo de Checkout: Debe guiar al comprador, calcular total desde BD y persistir la orden")
    void testFullCheckoutJourney() {
        String customerId = "client-full-001";
        String expectedSessionId = "tenant-hn-muebles:WEB:" + customerId;

        // Paso 1: Inicio de compra
        BotReply r1 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WEB, customerId, "Quiero comprar la silla Wynn", null
        ));
        assertEquals(CheckoutStep.NAME, r1.step());
        assertTrue(r1.text().toLowerCase().contains("nombre"));

        // Paso 2: Proporcionar Nombre
        BotReply r2 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WEB, customerId, "Carlos Mendoza", null
        ));
        assertEquals(CheckoutStep.QUANTITY, r2.step());

        // Paso 3: Proporcionar Cantidad (2 unidades)
        BotReply r3 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WEB, customerId, "Quiero 2 sillas", null
        ));
        assertEquals(CheckoutStep.ADDRESS, r3.step());

        // Paso 4: Proporcionar Dirección
        BotReply r4 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WEB, customerId, "Colonia Palmira, casa 402, Tegucigalpa", null
        ));
        assertEquals(CheckoutStep.PHONE, r4.step());

        // Paso 5: Proporcionar Teléfono -> pasa directo a CONFIRM sin ofrecer factura proactivamente
        BotReply r5 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WEB, customerId, "9988-7766", null
        ));
        assertEquals(CheckoutStep.CONFIRM, r5.step());
        assertFalse(r5.text().toLowerCase().contains("requieres factura"), "No debe ofrecer factura proactivamente");

        // Paso 6: Confirmación Definitiva (Consumidor Final por defecto)
        BotReply r7 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WEB, customerId, "¡Sí, confirmo el pedido!", null
        ));
        assertEquals(CheckoutStep.IDLE, r7.step(), "Al completar el pedido, el bot retorna a IDLE");
        assertNotNull(r7.confirmedOrder());
        assertTrue(r7.confirmedOrder().orderNumber().startsWith("SMAK-ORD-"));
        assertEquals("Carlos Mendoza", r7.confirmedOrder().customerName());
        assertEquals(2, r7.confirmedOrder().quantity());
        assertEquals(new BigDecimal("5900.00"), r7.confirmedOrder().total());
        assertTrue(r7.text().contains("entre 1 y 2 días hábiles, lo más seguro"), "Tegucigalpa usa ventana 1-2 días lo más seguro");
        assertFalse(r7.text().contains("*"), "Sin negritas ni asteriscos");

        verify(orderRepo, times(1)).save(any(Order.class));

        ChatSession savedSession = sessionStore.get(expectedSessionId);
        assertNotNull(savedSession);
        assertEquals(CheckoutStep.IDLE, savedSession.getStep());
        assertNull(savedSession.getCheckout());
        assertFalse(savedSession.getHistory().isEmpty(), "Debe guardar el historial conversacional");
    }

    @Test
    @DisplayName("Coherencia de contexto: si el cliente pide 'mejor no, quiero otro modelo' y pregunta 'ese lo tiene color verde', responde del nuevo modelo y no del anterior")
    void testSwitchModelAndAskColorCoherence() {
        String customerId = "client-coherence-001";

        // 1. El cliente inicia viendo o comprando el Sillón Ejecutivo Miles
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, customerId, "Quiero comprar el Sillón Ejecutivo Miles", null
        ));

        // 2. El cliente se arrepiente y dice "mejor no , quiero otro modelo"
        BotReply rSwitch = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, customerId, "mejor no , quiero otro modelo", null
        ));
        assertEquals(CheckoutStep.IDLE, rSwitch.step(), "Debe cancelar el checkout anterior");
        assertNotNull(rSwitch.product(), "Debe proponer el nuevo producto alternativo");
        assertNotEquals("SKM-959-CA-NE", rSwitch.product().sku(), "Debe cambiar el producto activo a otro modelo");
        String newProductName = rSwitch.product().name();

        // 3. El cliente pregunta "ese lo tiene color verde"
        BotReply rColor = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, customerId, "ese lo tiene color verde", null
        ));
        assertEquals(rSwitch.product().sku(), rColor.product().sku(), "Debe responder sobre el nuevo modelo y NO volver al Sillón Miles");
        assertTrue(rColor.text().contains(newProductName), "La respuesta de colores debe ser del modelo actual en conversación");
        assertFalse(rColor.text().contains("Sillón Ejecutivo Miles"), "No debe responder colores del producto descartado");
    }

    @Test
    @DisplayName("Comandos globales: 'reiniciar', 'cancelar' y 'menu' deben reiniciar la conversación en cualquier estado")
    void testGlobalResetCancelAndMenuCommands() {
        String sessionId = "sess-reset-cmd-" + UUID.randomUUID();

        // 1. Escribir 'reiniciar'
        BotReply r1 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles",
                Channel.WHATSAPP,
                sessionId,
                "reiniciar",
                null
        ));
        assertEquals(CheckoutStep.IDLE, r1.step());
        assertFalse(r1.human());
        assertTrue(r1.text().contains("Conversación reiniciada") || r1.text().contains("Bienvenido"),
                "Debe dar bienvenida al reiniciar");

        // 2. Escribir 'cancelar' fuera de checkout
        BotReply r2 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles",
                Channel.WHATSAPP,
                sessionId,
                "cancelar",
                null
        ));
        assertEquals(CheckoutStep.IDLE, r2.step());
        assertFalse(r2.human());
        assertFalse(r2.text().contains("no logré entender"), "No debe caer en fallback al escribir cancelar");

        // 3. Escribir 'menu'
        BotReply r3 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles",
                Channel.WHATSAPP,
                sessionId,
                "menu",
                null
        ));
        assertEquals(CheckoutStep.IDLE, r3.step());
        assertFalse(r3.human());
        assertTrue(r3.text().contains("Bienvenido") || r3.text().contains("modelos"),
                "Debe mostrar el menú de bienvenida al escribir menu");
    }

    @Test
    @DisplayName("Debe resolver SKU promocional/variante mediante keywords (ej. EZRY123 -> SKM-935-NE)")
    void testAliasSkuResolutionThroughKeywords() {
        Product ezriChair = new Product(
                UUID.randomUUID(),
                "tenant-hn-muebles",
                "SKM-935-NE",
                "Silla Ejecutiva Ezri Smak Office",
                "Silla ejecutiva de malla transpirable",
                new BigDecimal("2100.00"),
                new BigDecimal("1790.00"),
                80,
                "47 × 92 cm",
                "120 kg",
                "Negro",
                "Sillas y Bancos",
                List.of("silla", "ezri", "ezry123", "skm-935-ne"),
                List.of("https://static.wixstatic.com/media/f6ccd1_e2137f01d32144a9bb12852795b7166c~mv2.png"),
                true
        );
        when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(List.of(ezriChair));

        BotReply reply = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles",
                Channel.WHATSAPP,
                "sess-alias-ezry-" + UUID.randomUUID(),
                "Quiero esta EZRY123",
                null
        ));

        assertNotNull(reply.product());
        assertEquals("SKM-935-NE", reply.product().sku());
        assertEquals(CheckoutStep.NAME, reply.step());
    }

    @Test
    @DisplayName("Coherencia de categoría: si piden otros modelos de silla, JAMÁS debe mostrar una hamaca")
    void testAlternativeChairModelsNeverShowsHammock() {
        Product hammock = new Product(
                UUID.randomUUID(),
                "tenant-hn-muebles",
                "ZGB-210-NE",
                "Hamaca de Jardín con Toldo Smak | Soporta hasta 260 kg",
                "Hamaca exterior",
                new BigDecimal("4200.00"),
                new BigDecimal("3650.00"),
                15,
                "170 × 110 × 153 cm",
                "260 kg",
                "Negro",
                "Jardín y Exterior",
                List.of("hamaca", "jardin", "toldo"),
                List.of("https://static.wixstatic.com/media/f6ccd1_342210b9a8cc491dbf83f06c20a5de8d~mv2.webp"),
                true
        );
        Product ezriChair = new Product(
                UUID.randomUUID(),
                "tenant-hn-muebles",
                "SKM-935-NE",
                "Silla Ejecutiva Ezri Smak Office",
                "Silla ejecutiva de malla",
                new BigDecimal("2100.00"),
                new BigDecimal("1790.00"),
                1,
                "47 × 92 cm",
                "120 kg",
                "Negro",
                "Sillas y Bancos",
                List.of("silla", "ezri", "ezry123"),
                List.of("https://static.wixstatic.com/media/f6ccd1_e2137f01d32144a9bb12852795b7166c~mv2.png"),
                true
        );
        // Hammock colocada primero en el catálogo a propósito para reproducir el bug
        when(productRepo.findActiveByTenant("tenant-hn-muebles"))
                .thenReturn(List.of(hammock, ezriChair, wynnChair));

        String cid = "client-sillas-" + UUID.randomUUID();
        salesEngine.process(new IncomingMessage("tenant-hn-muebles", Channel.WHATSAPP, cid, "Quiero 2 sillas Ezri EZRY123", null));

        BotReply reply = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "que otros modelos de silla tienes", null
        ));

        assertFalse(reply.text().toLowerCase().contains("hamaca"),
                "Jamás debe mostrar una hamaca cuando piden otros modelos de silla: " + reply.text());
        assertTrue(reply.text().contains("Wynn") || reply.text().toLowerCase().contains("silla"),
                "Debe ofrecer modelos reales de sillas");
    }

    @Test
    @DisplayName("Validación estricta Honduras: rechaza nombre sin apellido, dirección vaga, teléfono inválido y RTN no numérico")
    void testStrictHondurasValidationAndPhoneNeverSkipped() {
        String cid = "client-hn-val-" + UUID.randomUUID();

        // 1. Iniciar compra
        BotReply r1 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Quiero comprar la silla Wynn", null
        ));
        assertEquals(CheckoutStep.NAME, r1.step());

        // 2. Nombre sin apellido ("Enrique") -> debe rechazar y permanecer en NAME
        BotReply rNameBad = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Enrique", null
        ));
        assertEquals(CheckoutStep.NAME, rNameBad.step(), "Debe exigir nombre y al menos un apellido");

        // 3. Nombre completo válido
        BotReply rNameOk = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Carlos Mendoza", null
        ));
        assertEquals(CheckoutStep.QUANTITY, rNameOk.step());

        // 4. Cantidad válida
        BotReply rQtyOk = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "1", null
        ));
        assertEquals(CheckoutStep.ADDRESS, rQtyOk.step());

        // 5. Dirección vaga ("Tegucigalpa") -> debe rechazar y permanecer en ADDRESS
        BotReply rAddrBad = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Tegucigalpa", null
        ));
        assertEquals(CheckoutStep.ADDRESS, rAddrBad.step(), "Debe rechazar dirección incompleta sin colonia ni referencia");

        // 6. Dirección Honduras completa
        BotReply rAddrOk = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Col. Miramontes, calle principal casa 15, Tegucigalpa", null
        ));
        assertEquals(CheckoutStep.PHONE, rAddrOk.step());

        // 7. Teléfono inválido (muy corto / dígitos repetidos) -> debe quedarse en PHONE y NO saltar a factura
        BotReply rPhoneBad = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "12345", null
        ));
        assertEquals(CheckoutStep.PHONE, rPhoneBad.step(), "Debe rechazar teléfono inválido");

        // 8. Teléfono válido de 8 dígitos Honduras -> va directo a CONFIRM (no pregunta factura proactivamente)
        BotReply rPhoneOk = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "9988-7766", null
        ));
        assertEquals(CheckoutStep.CONFIRM, rPhoneOk.step());

        // 9. Cliente solicita factura por iniciativa propia -> debe pedir RTN de 14 dígitos
        BotReply rInvYes = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Sí quiero factura", null
        ));
        assertEquals(CheckoutStep.INVOICE_RTN, rInvYes.step());

        // 10. RTN con letras basura ("987hksjfh98hj") -> debe rechazar
        BotReply rRtnBad = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "987hksjfh98hj", null
        ));
        assertEquals(CheckoutStep.INVOICE_RTN, rRtnBad.step(), "Debe exigir RTN numérico de 14 dígitos");

        // 11. RTN válido de 14 dígitos
        BotReply rRtnOk = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "0801-1990-123456", null
        ));
        assertEquals(CheckoutStep.INVOICE_BUSINESS_NAME, rRtnOk.step());

        // 12. Razón social válida -> CONFIRM
        BotReply rBizOk = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Electroventas Honduras S.A.", null
        ));
        assertEquals(CheckoutStep.CONFIRM, rBizOk.step());

        // 13. Confirmar -> persiste orden completa con teléfono, RTN y auditoría
        BotReply rConf = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Confirmar", null
        ));
        assertEquals(CheckoutStep.IDLE, rConf.step());
        assertNotNull(rConf.confirmedOrder());
        assertEquals("9988-7766", rConf.confirmedOrder().customerPhone());
        assertEquals("08011990123456", rConf.confirmedOrder().rtn());
        assertFalse(rConf.confirmedOrder().auditHistory().isEmpty());
    }

    @Test
    @DisplayName("Guardrail backend: bloquea al LLM si intenta saltar el teléfono o confirmar pedido incompleto")
    void testGuardrailBlocksLlmFromSkippingPhoneStep() {
        AiSalesAssistantPort rogueAi = (tenant, catalog, rules, campaigns, orders, session, msg) -> {
            // Simula un LLM intentando confirmar o saltar a factura sin tener teléfono
            return new AiSalesAssistantPort.AssistantDecision(
                    "¿Requieres factura con RTN?",
                    CheckoutStep.REQUIRES_INVOICE,
                    "SKM-956-CA-NE",
                    false, false, true,
                    new AiSalesAssistantPort.DraftUpdate("SKM-956-CA-NE", 2, "Carlos Mendoza",
                            "Col. Palmira, calle 4 casa 12, Tegucigalpa", false, null, false, null, null)
            );
        };
        SalesEngineService strictEngine = new SalesEngineService(tenantRepo, productRepo, orderRepo, sessionRepo, rogueAi);

        String cid = "client-guard-" + UUID.randomUUID();
        ChatSession s = new ChatSession(
                ChatSession.buildId("tenant-hn-muebles", Channel.WHATSAPP, cid),
                "tenant-hn-muebles", Channel.WHATSAPP
        );
        CheckoutDraft d = CheckoutDraft.start(wynnChair, 2, "SMAK-ORD-9999", true);
        d.name = "Carlos Mendoza";
        d.address = "Col. Palmira, calle 4 casa 12, Tegucigalpa";
        s.setCheckout(d);
        s.setStep(CheckoutStep.ADDRESS);
        sessionStore.put(s.getId(), s);

        BotReply reply = strictEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Col. Palmira, calle 4 casa 12, Tegucigalpa", null
        ));

        assertEquals(CheckoutStep.PHONE, reply.step(), "El guardrail debe frenar el salto a factura/confirmación y exigir PHONE");
        assertNull(reply.confirmedOrder(), "No debe crear ninguna orden sin teléfono válido");
        verify(orderRepo, never()).save(any());
    }

    @Test
    @DisplayName("Cancelación de pedido por cliente: solicita motivo, guarda CANCELADO con motivo en BD y repone stock")
    void testCustomerOrderCancellationSavesReasonAndRestoresStock() {
        Order existingOrder = new Order(
                UUID.randomUUID(), "tenant-hn-muebles", "SMAK-ORD-1005",
                "Carlos Mendoza", "9988-7766", "Col. Palmira, Tegucigalpa",
                null, null, null,
                "SKM-956-CA-NE", wynnChair.name(), 2,
                wynnChair.salePrice(), wynnChair.salePrice().multiply(new BigDecimal("2")),
                OrderStatus.PENDIENTE, false, "Consumidor Final (Sin RTN)", null,
                null, "Cargo Expreso", java.time.OffsetDateTime.now(),
                "WHATSAPP", "50499887766", "Meta WhatsApp Cloud API",
                null, null, null, List.of()
        );
        when(orderRepo.findByNumberOrTracking("tenant-hn-muebles", "SMAK-ORD-1005"))
                .thenReturn(Optional.of(existingOrder));

        String cid = "client-cancel-" + UUID.randomUUID();
        BotReply r1 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Quiero cancelar mi pedido SMAK-ORD-1005", null
        ));
        assertEquals(CheckoutStep.CANCEL_REASON, r1.step(), "Debe pedir el motivo de cancelación");

        BotReply r2 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Me equivoqué de modelo de silla", null
        ));
        assertEquals(CheckoutStep.IDLE, r2.step());
        assertNotNull(r2.confirmedOrder());
        assertEquals(OrderStatus.CANCELADO, r2.confirmedOrder().status());
        assertEquals("Me equivoqué de modelo de silla", r2.confirmedOrder().cancellationReason());
        assertFalse(r2.confirmedOrder().auditHistory().isEmpty());

        verify(productRepo, times(1)).restoreStock("tenant-hn-muebles", wynnChair.id(), 2);
    }

    @Test
    @DisplayName("Imágenes: no mostrar aviso automático de 'Tenemos X fotos más'; enviar galería solo si el cliente pide más fotos")
    void testNoUnsolicitedMorePhotosHintSent() {
        Product multiImgChair = new Product(
                UUID.randomUUID(),
                "tenant-hn-muebles",
                "SKM-935-NE",
                "Silla Ejecutiva Ezri Smak Office",
                "Silla ergonómica ejecutiva en color negro",
                new BigDecimal("2200.00"),
                new BigDecimal("1790.00"),
                10,
                "100 x 55 cm",
                "130 kg",
                "Negro",
                "Sillas y Bancos",
                List.of("silla", "ezry", "ezri", "skm-935-ne"),
                List.of(
                        "https://img.example.com/ezri-1.jpg",
                        "https://img.example.com/ezri-2.jpg",
                        "https://img.example.com/ezri-3.jpg"
                ),
                true
        );
        when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(List.of(multiImgChair));

        String cid = "client-photos-" + UUID.randomUUID();
        BotReply r1 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Precio de la silla Ezri", null
        ));

        assertEquals(1, r1.images().size(), "Debe enviar la foto principal del producto");
        assertFalse(r1.text().toLowerCase().contains("fotos más"), "No debe mostrar aviso automático de fotos extra");
        assertFalse(r1.text().toLowerCase().contains("solo dime"), "No debe pedir que escriba 'más fotos'");

        BotReply r2 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "más fotos", null
        ));
        assertEquals(3, r2.images().size(), "Solo cuando el cliente pide explícitamente más fotos debe enviar la galería");

        // 3. Cuando el cliente escribe 'Mande foto', debe adjuntar la foto del producto
        String cidMande = "client-mande-" + UUID.randomUUID();
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidMande, "Quiero información de la silla Ezri", null
        ));
        BotReply rMande = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidMande, "Mande foto", null
        ));
        assertEquals(1, rMande.images().size(), "Debe enviar la foto cuando el cliente dice 'Mande foto'");

        // 4. Cuando el producto NO tiene fotos registradas y piden foto, debe aclarar que de momento no hay fotos
        Product noPhotoProduct = new Product(
                UUID.randomUUID(), "tenant-hn-muebles", "SKM-NOPIC-01",
                "Estante Metálico Minimalista", "Estante sin fotos",
                new BigDecimal("1500.00"), new BigDecimal("1200.00"), 10,
                "80 x 30 cm", "50 kg", "Negro", "Estantes",
                List.of("estante", "skm-nopic-01"),
                List.of(), true
        );
        when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(List.of(noPhotoProduct));
        String cidNoPic = "client-nopic-" + UUID.randomUUID();
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidNoPic, "Precio del estante", null
        ));
        BotReply rNoPic = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidNoPic, "Mande foto", null
        ));
        assertEquals(0, rNoPic.images().size(), "No debe adjuntar imágenes si el producto no tiene");
        assertTrue(rNoPic.text().toLowerCase().contains("no contamos con fotos") || rNoPic.text().toLowerCase().contains("no hay fotos"),
                "Debe informar explícitamente que no hay fotos de momento: " + rNoPic.text());
        assertFalse(rNoPic.text().toLowerCase().contains("aquí tienes la foto"),
                "PROHIBIDO decir 'aquí tienes la foto' si no hay fotos: " + rNoPic.text());
    }

    @Test
    @DisplayName("Tono limpio y precios fijos: sin emojis, sin negritas, sin 'Fíjate que', sin SKU ni rebajas")
    void testPlainToneNoEmojisBoldSkuOrPriceDrop() {
        Product ezriChair = new Product(
                UUID.randomUUID(), "tenant-hn-muebles", "SKM-935-NE",
                "Silla Ejecutiva Ezri Smak Office", "Silla ergonómica negra",
                new BigDecimal("2100.00"), new BigDecimal("1790.00"), 80,
                "47 × 92 cm", "120 kg", "Negro", "Sillas y Bancos",
                List.of("silla", "ezri", "skm-935-ne"),
                List.of("https://img.example.com/ezri-1.jpg"), true
        );
        when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(List.of(ezriChair));

        String cid = "client-clean-" + UUID.randomUUID();
        BotReply r1 = salesEngine.process(new IncomingMessage("tenant-hn-muebles", Channel.WHATSAPP, cid, "¿Cuánto cuesta la silla Ezri?", null));
        BotReply rDiscount = salesEngine.process(new IncomingMessage("tenant-hn-muebles", Channel.WHATSAPP, cid, "¿Me hacen descuento o mejor precio?", null));

        for (BotReply r : List.of(r1, rDiscount)) {
            assertFalse(r.text().contains("*"), "No debe contener asteriscos ni negritas: " + r.text());
            assertFalse(r.text().toLowerCase().contains("fíjate"), "No debe contener 'Fíjate que': " + r.text());
            assertFalse(r.text().toLowerCase().contains("fijate"), "No debe contener 'Fijate que': " + r.text());
            assertFalse(r.text().contains("SKM-935-NE"), "No debe mostrar código SKU al cliente: " + r.text());
            assertFalse(r.text().contains("2,100") || r.text().contains("2100"), "Solo mostrar precio actual: " + r.text());
            assertFalse(r.text().codePoints().anyMatch(cp -> cp >= 0x1F300 || (cp >= 0x2600 && cp <= 0x27BF)),
                    "No debe contener emojis: " + r.text());
        }
        assertTrue(rDiscount.text().toLowerCase().contains("fijo") || rDiscount.text().toLowerCase().contains("descuento"),
                "Debe aclarar que los precios son fijos sin rebajas: " + rDiscount.text());

        String rawWithMorePhotos = "Aquí tienes la información.\n\n📷 *(Tenemos 2 fotos más con más detalles de este modelo. Si deseas verlas, solo dime *más fotos)*";
        String cleaned = HondurasDeliveryPolicy.sanitizeCustomerReply(rawWithMorePhotos);
        assertFalse(cleaned.contains("fotos más"), "Debe erradicar aviso de fotos más: " + cleaned);
        assertFalse(cleaned.contains("solo dime"), "Debe erradicar aviso de solo dime: " + cleaned);
        assertFalse(cleaned.contains("Tenemos"), "Debe erradicar Tenemos: " + cleaned);
    }

    @Test
    @DisplayName("Logística HN: 2-3 días por defecto, 1-2 en las 6 ciudades, fechas aproximadas y protocolo de sábados")
    void testDeliveryWindowsByCitySpecificDateAndSaturday() {
        String cidGeneral = "client-city-comayagua";
        BotReply rComayagua = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WEB, cidGeneral, "¿Cuánto tarda el envío a Comayagua?", null
        ));
        assertTrue(rComayagua.text().contains("entre 2 y 3 días hábiles, lo más seguro"), rComayagua.text());
        assertFalse(rComayagua.text().contains("1 y 2 días"), rComayagua.text());

        for (String city : List.of("El Progreso Yoro", "San Pedro Sula", "Santa Rosa de Copán", "Tegucigalpa", "La Ceiba", "Choloma")) {
            BotReply rCity = salesEngine.process(new IncomingMessage(
                    "tenant-hn-muebles", Channel.WEB, "client-fast-" + city, "¿Cuánto tarda el envío a " + city + "?", null
            ));
            assertTrue(rCity.text().contains("entre 1 y 2 días hábiles, lo más seguro"),
                    "Ciudad rápida " + city + " falló: " + rCity.text());
        }

        BotReply rDate = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WEB, "client-date-001", "Lo necesito para el viernes exactamente", null
        ));
        assertTrue(rDate.text().contains("100%") && rDate.text().toLowerCase().contains("aproximadas"),
                "Debe aclarar que no se compromete 100% a una fecha exacta: " + rDate.text());

        BotReply rSab = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WEB, "client-sab-001", "¿Me lo pueden entregar el sábado?", null
        ));
        String low = rSab.text().toLowerCase();
        assertTrue(low.contains("agencia") && low.contains("no en todos los lugares"), "Debe sugerir agencia y aclarar cobertura limitada: " + rSab.text());
        assertTrue(low.contains("pareja") || low.contains("alguien"), "Debe preguntar si vive con alguien que reciba y pague: " + rSab.text());
    }

    @Test
    @DisplayName("Mayoreo: para transferir por 2 unidades tiene que ser SET; individuales mismo precio hasta 4 piezas, a partir de 5 pasa a especialista de mayoreo")
    void testQuantityHumanHandoverGeneralVsSetTolix() {
        Product tolixSingle = new Product(
                UUID.randomUUID(), "tenant-hn-muebles", "SKM-941-NE",
                "Silla Metálica Estilo Tolix Smak - Negro Mate", "Silla Tolix",
                new BigDecimal("1100.00"), new BigDecimal("890.00"), 60,
                "45 x 85 cm", "150 kg", "Negro Mate", "Sillas y Bancos",
                List.of("silla tolix", "tolix", "skm-941-ne"),
                List.of("https://img.example.com/tolix.jpg"), true
        );
        Product tolixSet = new Product(
                UUID.randomUUID(), "tenant-hn-muebles", "SKM-SET-TOLIX-4",
                "Set de 4 Sillas Metálicas Estilo Tolix Smak - Negro Mate", "Set 4 sillas Tolix",
                new BigDecimal("3900.00"), new BigDecimal("3490.00"), 25,
                "45 x 85 cm", "150 kg", "Negro Mate", "Sillas y Bancos",
                List.of("set 4 sillas tolix", "set tolix", "skm-set-tolix-4"),
                List.of("https://img.example.com/tolix-set.jpg"), true
        );
        when(productRepo.findActiveByTenant("tenant-hn-muebles"))
                .thenReturn(List.of(wynnChair, tolixSingle, tolixSet));

        // 1. Producto individual (Silla Wynn): pedir 2 unidades NO traslada (venta normal)
        BotReply rGeneral2 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-qty-gen2", "Quiero comprar 2 sillas Wynn", null
        ));
        assertEquals(CheckoutStep.NAME, rGeneral2.step(), "2 unidades de producto individual deben continuar con NAME normal");
        assertFalse(rGeneral2.human(), "No debe transferirse por 2 unidades de un producto individual");

        // 2. Producto individual (Silla Wynn): pedir 4 unidades NO traslada (mismo precio regular hasta 4 piezas)
        BotReply rGeneral4 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-qty-gen4", "Quiero 4 sillas Wynn", null
        ));
        assertEquals(CheckoutStep.NAME, rGeneral4.step());
        assertFalse(rGeneral4.human(), "4 unidades de producto individual se venden al precio regular");

        // 3. Producto individual: a partir de 5 piezas (5 sillas) SÍ traslada a especialista de mayoreo
        BotReply rGeneral5 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-qty-gen5", "Quiero 5 sillas Wynn", null
        ));
        assertEquals(CheckoutStep.HUMAN, rGeneral5.step());
        assertTrue(rGeneral5.human());
        assertTrue(rGeneral5.text().toLowerCase().contains("especialista de mayoreo"), "Debe mencionar especialista de mayoreo: " + rGeneral5.text());
        assertFalse(rGeneral5.text().toLowerCase().contains("asesor humano"), "PROHIBIDO decir asesor humano: " + rGeneral5.text());

        // 4. Producto SET (SKU con SET): pedir 1 set NO traslada
        BotReply rSet1 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-qty-set1", "Quiero 1 set de 4 sillas tolix", null
        ));
        assertEquals(CheckoutStep.NAME, rSet1.step());
        assertFalse(rSet1.human());

        // 5. Producto SET (SKU con SET): pedir 2 unidades (o más) SÍ traslada a especialista de mayoreo
        BotReply rSet2 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-qty-set2", "Quiero 2 set de 4 sillas tolix", null
        ));
        assertEquals(CheckoutStep.HUMAN, rSet2.step());
        assertTrue(rSet2.human());
        assertTrue(rSet2.text().toLowerCase().contains("especialista de mayoreo"), "Debe mencionar especialista de mayoreo en set: " + rSet2.text());
        assertFalse(rSet2.text().toLowerCase().contains("asesor humano"), "PROHIBIDO decir asesor humano: " + rSet2.text());

        // 6. Sanitizador: Erradicación estricta de 'asesor humano', 'supera el límite' y ofertas erróneas para 1-4 piezas
        String screenshotMsg = "Para la Silla Ejecutiva Ezri Smak Office, el pedido de 2 unidades requiere que te transfiera a un asesor humano, ya que se supera el límite de 2 unidades. Voy a proceder con eso. Un momento, por favor.";
        String sanitized = HondurasDeliveryPolicy.sanitizeCustomerReply(screenshotMsg);
        assertFalse(sanitized.toLowerCase().contains("asesor humano"));
        assertFalse(sanitized.toLowerCase().contains("supera el límite"));
        assertTrue(sanitized.toLowerCase().contains("especialista de mayoreo"));

        String screenshotDiscount = "Los precios publicados en nuestro catálogo son fijos y finales; no realizamos rebajas ni descuentos adicionales. Si deseas, puedo ayudarte a conectar con un especialista de mayoreo para coordinar tu pedido de 3 sillas. ¿Te gustaría proceder?";
        String sanitizedDiscount = HondurasDeliveryPolicy.sanitizeCustomerReply(screenshotDiscount);
        assertFalse(sanitizedDiscount.toLowerCase().contains("especialista de mayoreo"), "No debe ofrecer mayoreo para 3 sillas: " + sanitizedDiscount);
        assertFalse(sanitizedDiscount.toLowerCase().contains("proceder"), "No debe dejar huérfano 'proceder': " + sanitizedDiscount);
    }

    @Test
    @DisplayName("Precios fijos: 'no mejoras precio?' responde con precio fijo sin ofrecer mayoreo para <= 4 unidades")
    void testPriceDiscountInquiryDoesNotOfferWholesale() {
        when(productRepo.findActiveByTenant("tenant-hn-muebles"))
                .thenReturn(List.of(wynnChair));

        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-discount-test", "precio de la silla wynn", null
        ));

        BotReply rDiscount = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-discount-test", "no mejoras precio?", null
        ));

        assertFalse(rDiscount.human(), "No debe trasladar a humano ante consulta de rebaja");
        assertFalse(rDiscount.text().toLowerCase().contains("especialista de mayoreo"), "PROHIBIDO ofrecer especialista de mayoreo para pocas piezas: " + rDiscount.text());
        assertTrue(rDiscount.text().toLowerCase().contains("fijos y finales"), "Debe aclarar que los precios son fijos y finales: " + rDiscount.text());
    }

    @Test
    @DisplayName("Soporte: Garantías, piezas dañadas/rotas/faltantes y dudas de armado direccionan a Moisés (+504 3306-2631)")
    void testWarrantyAndAssemblyRoutingToMoises() {
        when(productRepo.findActiveByTenant("tenant-hn-muebles"))
                .thenReturn(List.of(wynnChair));

        // 1. Consulta de garantía por piezas rotas o dañadas
        BotReply rWarranty = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-support-1", "Se me dañó una pieza de la silla, tienen garantía por piezas rotas?", null
        ));
        assertTrue(rWarranty.text().contains("3306-2631"), "Debe incluir el número de Moisés: " + rWarranty.text());
        assertTrue(rWarranty.text().contains("Moisés"), "Debe mencionar a Moisés: " + rWarranty.text());
        assertTrue(rWarranty.text().contains("https://wa.me/50433062631"), "Debe incluir link directo de WhatsApp: " + rWarranty.text());

        // 2. Consulta de dudas de armado / instructivo
        BotReply rArmado = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-support-2", "Cómo se arma la silla? Tienen instructivo de armado?", null
        ));
        assertTrue(rArmado.text().contains("3306-2631"), "Debe incluir el teléfono de Moisés: " + rArmado.text());
        assertTrue(rArmado.text().contains("Moisés"), "Debe mencionar a Moisés: " + rArmado.text());

        // 3. Consulta de piezas faltantes durante checkout
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-support-3", "Quiero la silla Wynn", null
        ));
        BotReply rDuringCheckout = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-support-3", "y si me viene una pieza rota qué garantía dan?", null
        ));
        assertTrue(rDuringCheckout.text().contains("3306-2631"), "Debe resolver con el contacto de Moisés aún en checkout: " + rDuringCheckout.text());
    }

    @Test
    @DisplayName("Fotos: 'Mande foto' entrega 1 foto cuando existen; si no hay fotos aclara de inmediato y no envía imagen")
    void testPhotoRequestWithAndWithoutImages() {
        Product arrimeWithPhotos = new Product(
                UUID.randomUUID(), "tenant-hn-muebles", "ZGM-030-NE-NE",
                "Mesa Auxiliar de Arrime Smak - Acabado Símil Mármol Negro", "Mesa Auxiliar",
                new BigDecimal("1800.00"), new BigDecimal("1490.00"), 10,
                "45 x 30 x 60 cm", "50 kg", "Negro", "Mesas",
                List.of("mesa de arrime", "mesa auxiliar", "arrime", "zgm-030"),
                List.of("https://static.wixstatic.com/media/arrime1.png", "https://static.wixstatic.com/media/arrime2.png"),
                true
        );
        Product noPhotosProd = new Product(
                UUID.randomUUID(), "tenant-hn-muebles", "SKM-NO-PICS",
                "Mesa Especial Sin Fotos", "Mesa Sin Fotos",
                new BigDecimal("2000.00"), new BigDecimal("1700.00"), 5,
                "50 x 50 cm", "40 kg", "Blanco", "Mesas",
                List.of("mesa especial", "mesa sin fotos"),
                Collections.emptyList(),
                true
        );
        when(productRepo.findActiveByTenant("tenant-hn-muebles"))
                .thenReturn(List.of(wynnChair, arrimeWithPhotos, noPhotosProd));

        // 1. Caso con fotos: el cliente pregunta por medidas y luego pide 'Mande foto'
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-arrime-photo", "medidas de la mesa de arrime", null
        ));
        BotReply rFoto = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-arrime-photo", "Mande foto", null
        ));
        assertFalse(rFoto.images().isEmpty(), "Debe adjuntar al menos una foto cuando el producto las tiene");
        assertEquals("https://static.wixstatic.com/media/arrime1.png", rFoto.images().get(0));

        // 2. Caso sin fotos: el cliente pide fotos de un producto sin imágenes registradas
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-nopic", "precio de la mesa especial sin fotos", null
        ));
        BotReply rNoPic = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-nopic", "Mande foto", null
        ));
        assertTrue(rNoPic.images().isEmpty(), "No debe incluir imágenes si el producto no tiene fotos");
        assertTrue(rNoPic.text().toLowerCase().contains("no contamos con fotos disponibles"),
                "Debe indicar transparentemente que no cuenta con fotos disponibles: " + rNoPic.text());
        assertFalse(rNoPic.text().toLowerCase().contains("aquí tienes la foto") || rNoPic.text().toLowerCase().contains("aqui tienes la foto"),
                "PROHIBIDO prometer 'aquí tienes la foto' si no hay fotos: " + rNoPic.text());
    }

    @Test
    @DisplayName("Saludo inicial: Debe ser breve y sencillo ('Hola, ¿en qué puedo ayudarte?') sin textos largos de catálogo")
    void testPureGreetingIsBriefAndSimple() {
        when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(List.of(wynnChair));

        BotReply r1 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-greeting-1", "Hola", null
        ));
        assertEquals("Hola, ¿en qué puedo ayudarte?", r1.text().trim());

        BotReply r2 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-greeting-2", "Buenas tardes", null
        ));
        assertEquals("Hola, ¿en qué puedo ayudarte?", r2.text().trim());
    }

    @Test
    @DisplayName("Políticas de pago: 'cancelas' debe reemplazarse siempre por 'pagas' para evitar confusión")
    void testCancelasReplacedWithPagas() {
        String original = "El envío es completamente gratuito a cualquier parte del país. Solo cancelas el valor del producto al recibirlo en efectivo.";
        String sanitized = HondurasDeliveryPolicy.sanitizeCustomerReply(original);
        assertFalse(sanitized.toLowerCase().contains("cancelas"), "No debe contener 'cancelas'");
        assertTrue(sanitized.toLowerCase().contains("pagas"), "Debe contener 'pagas'");
    }

    @Test
    @DisplayName("Google Maps: Enlace maps.app.goo.gl en paso ADDRESS debe resolverse y avanzar al paso PHONE")
    void testGoogleMapsLinkInAddressStepAdvancesToPhone() {
        when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(List.of(wynnChair));

        // 1. Iniciar checkout con producto y cantidad explícita (1 unidad)
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-maps-1", "Quiero comprar 1 silla Wynn", null
        ));

        // 2. Proporcionar nombre -> avanza a ADDRESS
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-maps-1", "Carlos Mendoza", null
        ));

        // 3. Enviar enlace de Google Maps en paso ADDRESS -> avanza a PHONE
        BotReply rMaps = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-maps-1",
                "maps.app.goo.gl\nhttps://www.google.com/maps/place/CITYGYM/@15.8465108,-87.9385469,17z", null
        ));

        // Debe avanzar a PHONE con la dirección registrada
        assertEquals(CheckoutStep.PHONE, rMaps.step(), "Debe avanzar a PHONE tras recibir enlace Google Maps");
        assertNotNull(rMaps.orderDraft(), "El borrador debe existir");
        assertNotNull(rMaps.orderDraft().address, "La dirección debe haberse poblado");
        assertTrue(rMaps.orderDraft().address.contains("Puerto Cortés") || rMaps.orderDraft().address.contains("GPS"),
                "La dirección debe contener datos geográficos resueltos: " + rMaps.orderDraft().address);
        assertTrue(rMaps.text().toLowerCase().contains("telef") || rMaps.text().toLowerCase().contains("número"),
                "Debe solicitar el teléfono para continuar");
    }

    @Test
    @DisplayName("Factura RTN: Al ingresar RTN válido NO debe autoconfirmar; debe mostrar paso CONFIRM con botones y esperar confirmación explícita")
    void testInvoiceRtnFlowShowsConfirmStepWithButtonsBeforeFinalizing() {
        when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(List.of(wynnChair));

        // 1. Iniciar compra con cantidad explícita (1 unidad)
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-rtn-1", "Quiero comprar 1 silla Wynn", null
        ));
        // 2. Nombre -> avanza a ADDRESS
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-rtn-1", "Jun Perez", null
        ));
        // 3. Dirección -> avanza a PHONE
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-rtn-1", "Barrio El Centro, 3ra calle, San Pedro Sula", null
        ));
        // 4. Teléfono -> Llega a CONFIRM
        BotReply rPreConfirm = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-rtn-1", "9800-8559", null
        ));
        assertEquals(CheckoutStep.CONFIRM, rPreConfirm.step(), "Debe estar en paso CONFIRM con botones listos");

        // 5. Cliente solicita factura
        BotReply rAskInvoice = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-rtn-1", "Quiero factura", null
        ));
        assertEquals(CheckoutStep.INVOICE_RTN, rAskInvoice.step(), "Debe pedir el RTN");

        // 6. Cliente envía RTN válido de 14 dígitos -> solicita razón social o nombre para la factura
        BotReply rRtnSent = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-rtn-1", "08011990123456", null
        ));
        assertEquals(CheckoutStep.INVOICE_BUSINESS_NAME, rRtnSent.step(), "Debe solicitar la razón social para la factura con RTN");

        // 7. Cliente envía Nombre o Razón Social -> avanza a CONFIRM mostrando el resumen con RTN y los botones [Confirmar] / [Modificar]
        BotReply rBiz = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-rtn-1", "Jun Perez", null
        ));

        // Verificación clave: NO debe auto-confirmar la orden en este turno. Debe devolver paso CONFIRM para mostrar los botones
        assertEquals(CheckoutStep.CONFIRM, rBiz.step(), "El paso retornado debe ser CONFIRM para que se muestren los botones [Confirmar] / [Modificar]");
        assertNull(rBiz.confirmedOrder(), "La orden no debe estar finalizada en BD todavía");
        assertTrue(rBiz.text().contains("08011990123456"), "El resumen debe incluir el RTN: " + rBiz.text());

        // 8. Cliente confirma formalmente con el botón o texto Confirmar
        BotReply rFinal = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, "client-rtn-1", "Confirmar", null
        ));
        assertEquals(CheckoutStep.IDLE, rFinal.step(), "Una vez confirmado formalmente, finaliza a IDLE");
        assertNotNull(rFinal.confirmedOrder(), "La orden debe quedar registrada en BD");
        assertEquals("08011990123456", rFinal.confirmedOrder().rtn(), "El RTN debe guardarse en la orden");
    }

    @Test
    @DisplayName("Fotos reales: entrega hasta 3 fotos reales cuando existen; si no hay, aclara sin inventar")
    void testRealPhotosRequestWithAndWithoutRealImages() {
        Product withRealPhotos = new Product(
                UUID.randomUUID(), "tenant-hn-muebles", "ZGB-210-NE",
                "Hamaca Columpio de Jardín Smak", "Columpio con toldo",
                new BigDecimal("6500.00"), new BigDecimal("5490.00"), 12,
                "170 x 110 x 153 cm", "240 kg", "Negro", "Exterior",
                List.of("hamaca", "columpio", "zgb-210"),
                List.of("https://res.cloudinary.com/demo/image/upload/catalog-1.jpg"),
                List.of(
                        "https://res.cloudinary.com/demo/image/upload/real-1.jpg",
                        "https://res.cloudinary.com/demo/image/upload/real-2.jpg",
                        "https://res.cloudinary.com/demo/image/upload/real-3.jpg"
                ),
                null,
                true
        );
        Product withoutRealPhotos = new Product(
                UUID.randomUUID(), "tenant-hn-muebles", "SKM-NOREAL-01",
                "Escritorio Minimalista Roble", "Escritorio compacto",
                new BigDecimal("3200.00"), new BigDecimal("2890.00"), 8,
                "120 x 60 cm", "80 kg", "Roble", "Escritorios",
                List.of("escritorio", "roble"),
                List.of("https://res.cloudinary.com/demo/image/upload/desk-catalog.jpg"),
                List.of(),
                null,
                true
        );
        when(productRepo.findActiveByTenant("tenant-hn-muebles"))
                .thenReturn(List.of(withRealPhotos, withoutRealPhotos));

        // 1. Producto CON fotos reales -> envía las fotos reales (no las de catálogo)
        String cidWith = "client-real-photos-" + UUID.randomUUID();
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidWith, "Precio de la hamaca columpio", null
        ));
        BotReply rReal = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidWith, "Me puedes mandar fotos reales?", null
        ));
        assertEquals(3, rReal.images().size(), "Debe adjuntar las 3 fotos reales del producto");
        assertEquals("https://res.cloudinary.com/demo/image/upload/real-1.jpg", rReal.images().get(0));
        assertTrue(rReal.text().toLowerCase().contains("fotos reales"), "Debe indicar que son fotos reales: " + rReal.text());

        // 2. Producto SIN fotos reales -> aclara que no tiene fotos reales y ofrece la de catálogo
        String cidWithout = "client-no-real-" + UUID.randomUUID();
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidWithout, "Precio del escritorio roble", null
        ));
        BotReply rNoReal = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidWithout, "Tienes fotos reales?", null
        ));
        assertTrue(rNoReal.text().toLowerCase().contains("no contamos con fotos reales"),
                "Debe aclarar transparentemente que no hay fotos reales: " + rNoReal.text());
    }

    @Test
    @DisplayName("Video real: adjunta videoUrl cuando el producto tiene video; si no tiene, aclara sin prometer")
    void testRealVideoRequestWithAndWithoutVideo() {
        Product withVideo = new Product(
                UUID.randomUUID(), "tenant-hn-muebles", "ZGB-210-NE",
                "Hamaca Columpio de Jardín Smak", "Columpio con toldo",
                new BigDecimal("6500.00"), new BigDecimal("5490.00"), 12,
                "170 x 110 x 153 cm", "240 kg", "Negro", "Exterior",
                List.of("hamaca", "columpio", "zgb-210"),
                List.of("https://res.cloudinary.com/demo/image/upload/catalog-1.jpg"),
                List.of(),
                "https://res.cloudinary.com/demo/video/upload/hamaca-real.mp4",
                true
        );
        Product withoutVideo = new Product(
                UUID.randomUUID(), "tenant-hn-muebles", "SKM-NOVID-01",
                "Escritorio Minimalista Roble", "Escritorio compacto",
                new BigDecimal("3200.00"), new BigDecimal("2890.00"), 8,
                "120 x 60 cm", "80 kg", "Roble", "Escritorios",
                List.of("escritorio", "roble"),
                List.of("https://res.cloudinary.com/demo/image/upload/desk-catalog.jpg"),
                List.of(),
                null,
                true
        );
        when(productRepo.findActiveByTenant("tenant-hn-muebles"))
                .thenReturn(List.of(withVideo, withoutVideo));

        // 1. Producto CON video real -> adjunta videoUrl
        String cidVid = "client-video-" + UUID.randomUUID();
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidVid, "Info de la hamaca columpio", null
        ));
        BotReply rVid = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidVid, "Tienes video real del producto?", null
        ));
        assertEquals("https://res.cloudinary.com/demo/video/upload/hamaca-real.mp4", rVid.videoUrl(),
                "Debe devolver la URL del video real");
        assertTrue(rVid.text().toLowerCase().contains("video real"), "Debe mencionar el video real: " + rVid.text());

        // 2. Producto SIN video real -> videoUrl nulo y mensaje transparente
        String cidNoVid = "client-novid-" + UUID.randomUUID();
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidNoVid, "Info del escritorio roble", null
        ));
        BotReply rNoVid = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cidNoVid, "Me mandas un video?", null
        ));
        assertNull(rNoVid.videoUrl(), "No debe devolver videoUrl si el producto no tiene video");
        assertTrue(rNoVid.text().toLowerCase().contains("no contamos con video"),
                "Debe aclarar transparentemente que no cuenta con video de momento: " + rNoVid.text());
    }

    @Test
    @DisplayName("Cotización en checkout: 'cuanto por 2' y 'cuanto por 2 sillas' en paso NAME responde el precio total sin pedir guía como error")
    void testCuantoPor2DuringNameStepReturnsQuoteInsteadOfGuideError() {
        when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(List.of(wynnChair));

        String cid = "client-cuanto2-" + UUID.randomUUID();
        // 1. Cliente inicia intención de compra -> sesión queda en NAME esperando nombre completo
        BotReply rStart = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Quiero comprar 1 silla Wynn", null
        ));
        assertEquals(CheckoutStep.NAME, rStart.step());

        // 2. Cliente pregunta sin signo de interrogación: "cuanto por 2"
        BotReply rQuote1 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "cuanto por 2", null
        ));
        assertFalse(rQuote1.text().toLowerCase().contains("para registrar tu guía"),
                "NO debe responder error de guía ante 'cuanto por 2': " + rQuote1.text());
        assertTrue(rQuote1.text().contains("5,900") || rQuote1.text().contains("5900"),
                "Debe calcular y mostrar el total por 2 unidades (L.5,900): " + rQuote1.text());
        assertNotNull(rQuote1.orderDraft());
        assertEquals(2, rQuote1.orderDraft().quantity, "Debe actualizar el borrador a 2 unidades");

        // 3. Cliente pregunta nuevamente: "cuanto por 2 sillas"
        BotReply rQuote2 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "cuanto por 2 sillas", null
        ));
        assertFalse(rQuote2.text().toLowerCase().contains("para registrar tu guía"),
                "NO debe responder error de guía ante 'cuanto por 2 sillas': " + rQuote2.text());
        assertTrue(rQuote2.text().contains("5,900") || rQuote2.text().contains("5900"),
                "Debe mostrar el total por 2 sillas: " + rQuote2.text());

        // 4. Cliente dice "quiero 3 piezas" estando en NAME -> actualiza cantidad a 3 y responde amablemente
        BotReply rQty3 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "quiero 3 piezas", null
        ));
        assertFalse(rQty3.text().toLowerCase().contains("para registrar tu guía"),
                "NO debe dar error brusco de guía ante 'quiero 3 piezas': " + rQty3.text());
        assertNotNull(rQty3.orderDraft());
        assertEquals(3, rQty3.orderDraft().quantity, "Debe actualizar el borrador a 3 unidades");
    }

    @Test
    @DisplayName("Dirección con número de calle ('9 Calle') NO debe interpretarse como 9 unidades ni disparar mayoreo")
    void testAddressWithStreetNumberDoesNotTriggerWholesaleQuantity() {
        when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(List.of(wynnChair));

        String cid = "client-addr-9calle-" + UUID.randomUUID();
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Quiero comprar 1 silla Wynn", null
        ));
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Carlos Mendoza", null
        ));

        BotReply rAddr = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid,
                "R3W6+JH4 entre 4ta y 5ta Ave. Edificio KRISALES, 9 Calle, 21301 Puerto Cortes, Cortés, Honduras", null
        ));

        assertFalse(rAddr.human(), "Una dirección con '9 Calle' NUNCA debe disparar traslado a mayoreo: " + rAddr.text());
        assertEquals(CheckoutStep.PHONE, rAddr.step(), "Debe aceptar la dirección y avanzar a PHONE");
        assertNotNull(rAddr.orderDraft());
        assertEquals(1, rAddr.orderDraft().quantity, "La cantidad debe permanecer en 1, no en 9");
    }

    @Test
    @DisplayName("Reunión Adrian: slot-filling ('Adrián García, quiero dos'), rechaza 'Quiero la entrega en San Pedro' como nombre, dirección informal sin GPS, solo WhatsApp y botón Modificar")
    void testAdrianMeetingFullCheckoutRefinements() {
        when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(List.of(wynnChair));

        String cid = "client-adrian-flow-" + UUID.randomUUID();

        // 1. Iniciar compra -> entra a NAME
        BotReply r1 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Quiero comprar la silla Wynn", null
        ));
        assertEquals(CheckoutStep.NAME, r1.step());

        // 2. A3: "Quiero la entrega en San Pedro" NUNCA debe guardarse como nombre
        BotReply rBadName = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Quiero la entrega en San Pedro", null
        ));
        assertEquals(CheckoutStep.NAME, rBadName.step(), "No debe aceptar 'Quiero la entrega en San Pedro' como nombre");
        assertTrue(rBadName.orderDraft().name == null || rBadName.orderDraft().name.isBlank(),
                "El campo name debe seguir vacío");
        assertEquals("San Pedro Sula", rBadName.orderDraft().addressHint,
                "Debe guardar la ciudad como pista de dirección");

        // 3. A2: Slot-filling "Adrián García, quiero dos" -> guarda nombre Y cantidad=2 y avanza directo a ADDRESS sin mencionar GPS
        BotReply rMulti = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Adrián García, quiero dos", null
        ));
        assertEquals(CheckoutStep.ADDRESS, rMulti.step(), "Debe avanzar directo a ADDRESS sin volver a preguntar cantidad");
        assertEquals("Adrián García", rMulti.orderDraft().name);
        assertEquals(2, rMulti.orderDraft().quantity);
        assertFalse(rMulti.text().toUpperCase().contains("GPS"), "No debe mencionar GPS: " + rMulti.text());

        // 4. A6: Dirección informal por referencias -> aceptada y avanza a PHONE pidiendo aviso de solo-WhatsApp
        BotReply rAddr = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "La casa verde del barrio Sanfer dos calles abajo de la iglesia", null
        ));
        assertEquals(CheckoutStep.PHONE, rAddr.step());
        assertTrue(rAddr.orderDraft().address.contains("San Pedro Sula"),
                "Debe conservar la pista de ciudad San Pedro Sula: " + rAddr.orderDraft().address);

        // 5. A7: Teléfono con aviso "solo llamadas por whatsapp" -> guarda whatsappOnly=true y llega a CONFIRM
        BotReply rPhone = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "9800-8559 solo llamadas por whatsapp", null
        ));
        assertEquals(CheckoutStep.CONFIRM, rPhone.step());
        assertEquals("9800-8559", rPhone.orderDraft().phone);
        assertTrue(rPhone.orderDraft().whatsappOnly, "Debe marcar whatsappOnly=true");
        assertTrue(rPhone.text().toLowerCase().contains("whatsapp"), "El resumen debe mostrar la observación de WhatsApp: " + rPhone.text());

        // 6. A5: Pulsar "Modificar datos" -> pregunta qué dato cambiar sin borrar nada
        BotReply rModAsk = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Modificar datos", null
        ));
        assertEquals(CheckoutStep.CONFIRM, rModAsk.step());
        assertTrue(rModAsk.text().toLowerCase().contains("qué dato") || rModAsk.text().toLowerCase().contains("cambiar"));

        // 7. Cambiar cantidad a 3 -> conserva nombre, dirección, teléfono y whatsappOnly
        BotReply rModQty = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Cambiar cantidad a 3", null
        ));
        assertEquals(CheckoutStep.CONFIRM, rModQty.step());
        assertEquals(3, rModQty.orderDraft().quantity);
        assertEquals("Adrián García", rModQty.orderDraft().name);
        assertEquals("9800-8559", rModQty.orderDraft().phone);
        assertTrue(rModQty.orderDraft().whatsappOnly);

        // 8. Confirmar pedido -> persiste Order con whatsappOnly=true y shippingNotes
        BotReply rDone = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Confirmar", null
        ));
        assertEquals(CheckoutStep.IDLE, rDone.step());
        assertNotNull(rDone.confirmedOrder());
        assertTrue(rDone.confirmedOrder().whatsappOnly());
        assertEquals("Solo recibe llamadas por WhatsApp", rDone.confirmedOrder().shippingNotes());
        assertEquals("Cargo Expreso", rDone.confirmedOrder().trackingCarrier());
        assertNull(rDone.confirmedOrder().trackingNumber(), "La guía inicial debe quedar vacía");
    }

    @Test
    @DisplayName("BD-Primero y homologación: 'quiero 3' repetido responde siempre homologado sin cortar ni perder nombre/dirección")
    void testHomologatedQuiero3PreservesCheckoutDataAndNeverCutsFlow() {
        when(productRepo.findActiveByTenant("tenant-hn-muebles")).thenReturn(List.of(wynnChair));

        String cid = "client-homolog-3-" + UUID.randomUUID();

        // 1. Consultar producto para fijarlo en sesión
        salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Precio de la silla Wynn", null
        ));

        // 2. Escribir "quiero 3" la primera vez -> homologado, pide NAME
        BotReply r1 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "quiero 3", null
        ));
        assertEquals(CheckoutStep.NAME, r1.step());
        assertEquals(3, r1.orderDraft().quantity);
        assertTrue(r1.text().contains("3 unidades"), "Debe confirmar 3 unidades: " + r1.text());

        // 3. Escribir "quiero 3" una segunda vez -> respuesta idéntica y homologada, sigue en NAME
        BotReply r2 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "quiero 3", null
        ));
        assertEquals(CheckoutStep.NAME, r2.step());
        assertEquals(r1.text(), r2.text(), "Respuestas ante 'quiero 3' deben estar 100% homologadas");

        // 4. Dar nombre completo -> avanza a ADDRESS
        BotReply rName = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "Carlos Mendoza", null
        ));
        assertEquals(CheckoutStep.ADDRESS, rName.step());
        assertEquals("Carlos Mendoza", rName.orderDraft().name);

        // 5. Escribir "quiero 3" estando en ADDRESS -> NO pierde "Carlos Mendoza" y continúa pidiendo ADDRESS
        BotReply r3 = salesEngine.process(new IncomingMessage(
                "tenant-hn-muebles", Channel.WHATSAPP, cid, "quiero 3", null
        ));
        assertEquals(CheckoutStep.ADDRESS, r3.step(), "No debe perder el nombre ni regresar a NAME");
        assertEquals("Carlos Mendoza", r3.orderDraft().name, "Debe conservar el nombre previamente capturado");
        assertEquals(3, r3.orderDraft().quantity);
    }
}
