package com.smakbot.core.infrastructure.persistence.adapter;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.ports.out.ProductRepositoryPort;
import com.smakbot.core.infrastructure.persistence.entity.ProductEntity;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Component
public class ProductJpaAdapter implements ProductRepositoryPort {

    private static final Logger log = LoggerFactory.getLogger(ProductJpaAdapter.class);
    private static final String KEY_PREFIX = "smakbot:catalog:";

    private final SpringDataProductRepository repo;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Duration catalogTtl;

    public ProductJpaAdapter(
            SpringDataProductRepository repo,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            @Value("${smakbot.redis.catalog-ttl-minutes:60}") long catalogTtlMinutes) {
        this.repo = repo;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.catalogTtl = Duration.ofMinutes(catalogTtlMinutes);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void evictCatalogCacheOnStartup() {
        try {
            Set<String> keys = redisTemplate.keys(KEY_PREFIX + "*");
            if (keys != null && !keys.isEmpty()) {
                redisTemplate.delete(keys);
                log.info("Caché Redis de catálogos limpiada al iniciar ({} claves)", keys.size());
            }
        } catch (Exception ex) {
            log.warn("No se pudo limpiar caché de catálogos al iniciar: {}", ex.getMessage());
        }
    }

    @Override
    public List<Product> findActiveByTenant(String tenantId) {
        String key = KEY_PREFIX + tenantId;

        // 1. Intento de lectura ultrarrápida en Redis (< 1ms)
        try {
            String json = redisTemplate.opsForValue().get(key);
            if (json != null && !json.isBlank()) {
                List<Product> cached = objectMapper.readValue(json, new TypeReference<List<Product>>() {});
                log.debug("Catálogo de productos para tenant [{}] recuperado desde Redis ({} items)", tenantId, cached.size());
                return cached;
            }
        } catch (Exception ex) {
            log.warn("Fallo al leer catálogo de Redis para tenant [{}]. Fallback a PostgreSQL: {}", tenantId, ex.getMessage());
        }

        // 2. Consulta a PostgreSQL y calentamiento de caché
        List<Product> products = repo.findByTenantIdAndActiveTrue(tenantId).stream().map(this::toDomain).toList();

        try {
            String json = objectMapper.writeValueAsString(products);
            redisTemplate.opsForValue().set(key, json, catalogTtl);
            log.debug("Catálogo para tenant [{}] cacheado en Redis con TTL de {} min", tenantId, catalogTtl.toMinutes());
        } catch (Exception ex) {
            log.warn("No se pudo cachear catálogo en Redis para tenant [{}]: {}", tenantId, ex.getMessage());
        }

        return products;
    }

    @Override
    public Optional<Product> findById(UUID id) {
        return repo.findById(id).map(this::toDomain);
    }

    @Override
    public Optional<Product> findFreshBySku(String tenantId, String sku) {
        if (tenantId == null || tenantId.isBlank() || sku == null || sku.isBlank()) {
            return Optional.empty();
        }
        return repo.findByTenantIdAndSkuIgnoreCase(tenantId, sku.trim()).map(this::toDomain);
    }

    @Override
    @Transactional
    public boolean tryDecrementStock(String tenantId, UUID productId, int quantity) {
        if (tenantId == null || tenantId.isBlank() || productId == null || quantity <= 0) {
            return false;
        }
        int updated = repo.decrementStockAtomically(productId, tenantId, quantity);
        if (updated > 0) {
            evictCatalogCacheAfterCommit(tenantId);
            return true;
        }
        return false;
    }

    @Override
    @Transactional
    public void restoreStock(String tenantId, UUID productId, int quantity) {
        if (tenantId == null || tenantId.isBlank() || productId == null || quantity <= 0) {
            return;
        }
        int updated = repo.incrementStockAtomically(productId, tenantId, quantity);
        if (updated > 0) {
            evictCatalogCacheAfterCommit(tenantId);
        }
    }

    private void evictCatalogCacheAfterCommit(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictCatalogCache(tenantId);
                }
            });
        } else {
            evictCatalogCache(tenantId);
        }
    }

    @Override
    public boolean existsBySku(String tenantId, String sku) {
        return repo.existsByTenantIdAndSkuIgnoreCase(tenantId, sku);
    }

    @Override
    public void deleteById(UUID id) {
        repo.findById(id).ifPresent(entity -> evictCatalogCache(entity.getTenantId()));
        repo.deleteById(id);
    }

    private void evictCatalogCache(String tenantId) {
        if (tenantId == null) return;
        try {
            redisTemplate.delete(KEY_PREFIX + tenantId);
            log.info("Caché de catálogo Redis invalidada para tenant [{}]", tenantId);
        } catch (Exception ex) {
            log.warn("Error al invalidar caché de catálogo para tenant [{}]: {}", tenantId, ex.getMessage());
        }
    }

    @Override
    public Product save(Product p) {
        ProductEntity entity = (p.id() != null)
                ? repo.findById(p.id()).orElseGet(ProductEntity::new)
                : repo.findByTenantIdAndSkuIgnoreCase(p.tenantId(), p.sku()).orElseGet(ProductEntity::new);

        entity.setTenantId(p.tenantId());
        entity.setSku(p.sku());
        entity.setName(p.name());
        entity.setDescription(p.description());
        entity.setRegularPrice(p.regularPrice());
        entity.setSalePrice(p.salePrice());
        entity.setStock(p.stock());
        entity.setDimensions(p.dimensions());
        entity.setWeightLimit(p.weightLimit());
        entity.setColors(p.colors());
        entity.setCategory(p.category());
        entity.setKeywords(p.keywords());
        entity.setImages(p.images());
        entity.setRealImages(p.realImages());
        entity.setRealVideoUrl(p.realVideoUrl());
        entity.setVerticalAttributes(p.verticalAttributes());
        entity.setActive(p.active());

        ProductEntity saved = repo.save(entity);
        evictCatalogCache(saved.getTenantId());
        return toDomain(saved);
    }

    private Product toDomain(ProductEntity e) {
        return new Product(
                e.getId(), e.getTenantId(), e.getSku(), e.getName(), e.getDescription(),
                e.getRegularPrice(), e.getSalePrice(), e.getStock(), e.getDimensions(),
                e.getWeightLimit(), e.getColors(), e.getCategory(), e.getKeywords(), e.getImages(),
                e.getRealImages(), e.getRealVideoUrl(), e.isActive(), e.getVerticalAttributes()
        );
    }
}
