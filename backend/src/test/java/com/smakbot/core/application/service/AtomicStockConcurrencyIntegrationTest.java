package com.smakbot.core.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.domain.model.BotReply;
import com.smakbot.core.domain.model.Channel;
import com.smakbot.core.domain.model.ChatSession;
import com.smakbot.core.domain.model.CheckoutDraft;
import com.smakbot.core.domain.model.CheckoutStep;
import com.smakbot.core.domain.model.IncomingMessage;
import com.smakbot.core.domain.model.Order;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.ChatSessionRepositoryPort;
import com.smakbot.core.domain.ports.out.OrderRepositoryPort;
import com.smakbot.core.domain.ports.out.ProductRepositoryPort;
import com.smakbot.core.domain.ports.out.TenantRepositoryPort;
import com.smakbot.core.infrastructure.adapter.out.openai.OpenAiSalesAssistantAdapter;
import com.smakbot.core.infrastructure.persistence.adapter.ProductJpaAdapter;
import com.smakbot.core.infrastructure.persistence.entity.ProductEntity;
import com.smakbot.core.infrastructure.persistence.entity.TenantEntity;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataOrderRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataProductRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataTenantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class AtomicStockConcurrencyIntegrationTest {

    @Autowired private SpringDataTenantRepository springTenantRepo;
    @Autowired private SpringDataProductRepository springProductRepo;
    @Autowired private SpringDataOrderRepository springOrderRepo;
    @Autowired private OrderRepositoryPort orderRepo;
    @Autowired private TenantRepositoryPort tenantRepo;
    @Autowired private PlatformTransactionManager transactionManager;

    private StringRedisTemplate mockRedis;
    private ValueOperations<String, String> valueOps;
    private ProductRepositoryPort productRepo;
    private Map<String, ChatSession> sessionStore;
    private SalesEngineService salesEngine;
    private ObjectMapper objectMapper;

    private static final String TENANT_ID = "smak-conc";

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        objectMapper = new ObjectMapper();
        springOrderRepo.deleteAll();
        springProductRepo.deleteAll();
        springTenantRepo.findById(TENANT_ID).ifPresent(springTenantRepo::delete);

        TenantEntity te = new TenantEntity();
        te.setId(TENANT_ID);
        te.setName("SMAK Concurrency Test");
        te.setCountry("Honduras");
        te.setCurrency("HNL");
        te.setActive(true);
        springTenantRepo.save(te);

        mockRedis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(mockRedis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenReturn(null);

        productRepo = new ProductJpaAdapter(springProductRepo, mockRedis, objectMapper, 60);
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

        salesEngine = new SalesEngineService(
                tenantRepo,
                productRepo,
                orderRepo,
                sessionRepo,
                new OpenAiSalesAssistantAdapter("", "gpt-4.1-mini", "https://api.openai.com/v1", objectMapper),
                null,
                null,
                null,
                null
        );
        salesEngine.setTransactionManager(transactionManager);
    }

    private Product createProduct(String sku, String name, String category, int stock) {
        return productRepo.save(new Product(
                null, TENANT_ID, sku, name, "Mueble de prueba",
                new BigDecimal("2500"), new BigDecimal("1990"),
                stock, "60x60x120 cm", "120 kg", "Negro", category,
                List.of(sku.toLowerCase(), "silla"), List.of(), true
        ));
    }

    private void prepareConfirmSession(String customerId, Product primary, int qty, String compositeSkuOverride) {
        String sessionId = ChatSession.buildId(TENANT_ID, Channel.WEB, customerId);
        ChatSession s = new ChatSession(sessionId, TENANT_ID, Channel.WEB);
        s.setSelectedSku(primary.sku());
        CheckoutDraft draft = CheckoutDraft.start(primary, qty, null, true);
        if (compositeSkuOverride != null) {
            draft.productSku = compositeSkuOverride;
        }
        draft.name = "Carlos Mendoza";
        draft.recipientName = "Carlos Mendoza";
        draft.address = "Colonia Palmira Tegucigalpa frente a plaza";
        draft.phone = "9800-8559";
        draft.invoiceAnswered = true;
        draft.requiresInvoice = false;
        s.setCheckout(draft);
        s.setStep(CheckoutStep.CONFIRM);
        sessionStore.put(sessionId, s);
    }

    @Test
    @DisplayName("Concurrencia real sobre última unidad: solo 1 cliente confirma, el otro recibe mensaje amable y Redis se invalida")
    void testConcurrentLastUnitConfirmAllowsOnlyOneOrder() throws Exception {
        Product chair = createProduct("SMK-LAST-1", "Silla Gamer Última Unidad", "Sillas", 1);
        createProduct("SMK-ALT-1", "Silla Ergonómica Alternativa", "Sillas", 4);

        prepareConfirmSession("buyer-1", chair, 1, null);
        prepareConfirmSession("buyer-2", chair, 1, null);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Future<BotReply> f1 = pool.submit(() -> {
            ready.countDown();
            go.await(5, TimeUnit.SECONDS);
            return salesEngine.process(new IncomingMessage(TENANT_ID, Channel.WEB, "buyer-1", "Confirmar", null));
        });
        Future<BotReply> f2 = pool.submit(() -> {
            ready.countDown();
            go.await(5, TimeUnit.SECONDS);
            return salesEngine.process(new IncomingMessage(TENANT_ID, Channel.WEB, "buyer-2", "Confirmar", null));
        });

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        go.countDown();

        BotReply r1 = f1.get(15, TimeUnit.SECONDS);
        BotReply r2 = f2.get(15, TimeUnit.SECONDS);
        pool.shutdownNow();

        int confirmedCount = (r1.confirmedOrder() != null ? 1 : 0) + (r2.confirmedOrder() != null ? 1 : 0);
        assertEquals(1, confirmedCount, "Solo exactamente 1 compra concurrente debe confirmarse");

        BotReply loser = r1.confirmedOrder() == null ? r1 : r2;
        assertEquals(CheckoutStep.IDLE, loser.step());
        assertTrue(loser.text().toLowerCase().contains("agot"), "Debe informar amablemente que se agotó: " + loser.text());

        ProductEntity after = springProductRepo.findByTenantIdAndSkuIgnoreCase(TENANT_ID, "SMK-LAST-1").orElseThrow();
        assertEquals(0, after.getStock(), "El stock nunca debe quedar negativo");
        assertEquals(1, orderRepo.countByTenant(TENANT_ID), "Solo debe existir 1 orden persistida en BD");
        verify(mockRedis, atLeastOnce()).delete("smakbot:catalog:" + TENANT_ID);
    }

    @Test
    @DisplayName("Si Redis reporta stock obsoleto (>0) pero PostgreSQL tiene stock 0, rechaza la confirmación sin crear orden")
    void testStaleRedisCacheStockNeverApprovesOutOfStockPurchase() throws Exception {
        Product chair = createProduct("SMK-STALE-1", "Silla Stock Cero", "Sillas", 1);
        createProduct("SMK-ALT-2", "Silla Disponible Simil", "Sillas", 3);

        // Simular que Redis tiene caché obsoleta con stock = 5
        Product staleCachedChair = chair.withStock(5);
        String staleJson = objectMapper.writeValueAsString(List.of(staleCachedChair));
        when(valueOps.get("smakbot:catalog:" + TENANT_ID)).thenReturn(staleJson);

        // Descontar en PostgreSQL por fuera sin invalidar Redis -> BD queda en stock = 0
        Integer directUpdated = new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .execute(status -> springProductRepo.decrementStockAtomically(chair.id(), TENANT_ID, 1));
        assertEquals(1, directUpdated);

        prepareConfirmSession("buyer-stale", staleCachedChair, 1, null);
        BotReply reply = salesEngine.process(new IncomingMessage(TENANT_ID, Channel.WEB, "buyer-stale", "Confirmar", null));

        assertNull(reply.confirmedOrder(), "No debe aprobar compra leyendo stock obsoleto desde Redis");
        assertEquals(CheckoutStep.IDLE, reply.step());
        assertTrue(reply.text().toLowerCase().contains("agot"), reply.text());
        assertEquals(0, orderRepo.countByTenant(TENANT_ID));
    }

    @Test
    @DisplayName("Si falla tryDecrementStock en el segundo ítem de un bundle, hace rollback total del primer ítem y de la orden")
    void testMultiItemBundleRollsBackOnPartialOutOfStock() {
        Product itemA = createProduct("SMK-BUN-A", "Escritorio Base", "Escritorios", 2);
        Product itemB = createProduct("SMK-BUN-B", "Silla Complemento", "Sillas", 1);

        // Envolver productRepo con spy para que itemA descuente realmente en BD y el segundo ítem falle atómicamente al confirmar
        ProductRepositoryPort spyRepo = spy(productRepo);
        doReturn(false).when(spyRepo).tryDecrementStock(TENANT_ID, itemB.id(), 1);
        SalesEngineService spyEngine = new SalesEngineService(
                tenantRepo,
                spyRepo,
                orderRepo,
                new ChatSessionRepositoryPort() {
                    @Override public Optional<ChatSession> findById(String id) { return Optional.ofNullable(sessionStore.get(id)); }
                    @Override public ChatSession save(ChatSession s) { sessionStore.put(s.getId(), s); return s; }
                    @Override public void deleteById(String id) { sessionStore.remove(id); }
                },
                new OpenAiSalesAssistantAdapter("", "gpt-4.1-mini", "https://api.openai.com/v1", objectMapper),
                null, null, null, null
        );
        spyEngine.setTransactionManager(transactionManager);

        prepareConfirmSession("buyer-bundle", itemA, 1, "SMK-BUN-A + SMK-BUN-B");

        BotReply reply = spyEngine.process(new IncomingMessage(TENANT_ID, Channel.WEB, "buyer-bundle", "Confirmar", null));

        verify(spyRepo, times(1)).tryDecrementStock(TENANT_ID, itemA.id(), 1);
        verify(spyRepo, times(1)).tryDecrementStock(TENANT_ID, itemB.id(), 1);
        assertNull(reply.confirmedOrder(), "No debe crear orden ante fallo de stock parcial");
        assertEquals(0, orderRepo.countByTenant(TENANT_ID), "Cero órdenes creadas en BD");
        ProductEntity itemAAfter = springProductRepo.findByTenantIdAndSkuIgnoreCase(TENANT_ID, "SMK-BUN-A").orElseThrow();
        assertEquals(2, itemAAfter.getStock(), "El descuento SQL del ítem A debió revertirse por rollback transaccional");
        assertTrue(reply.text().toLowerCase().contains("agot"), reply.text());
    }
}
