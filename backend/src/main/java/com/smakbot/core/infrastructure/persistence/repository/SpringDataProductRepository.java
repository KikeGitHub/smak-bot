package com.smakbot.core.infrastructure.persistence.repository;

import com.smakbot.core.infrastructure.persistence.entity.ProductEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SpringDataProductRepository extends JpaRepository<ProductEntity, UUID> {
    List<ProductEntity> findByTenantIdAndActiveTrue(String tenantId);
    boolean existsByTenantIdAndSkuIgnoreCase(String tenantId, String sku);
    Optional<ProductEntity> findByTenantIdAndSkuIgnoreCase(String tenantId, String sku);
    long countByTenantId(String tenantId);
    long countByTenantIdAndActiveTrue(String tenantId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ProductEntity p SET p.stock = p.stock - :qty, p.updatedAt = :updatedAt WHERE p.id = :id AND p.tenantId = :tenantId AND p.stock >= :qty")
    int decrementStockAtomically(
            @Param("id") UUID id,
            @Param("tenantId") String tenantId,
            @Param("qty") int qty,
            @Param("updatedAt") OffsetDateTime updatedAt
    );

    default int decrementStockAtomically(UUID id, String tenantId, int qty) {
        return decrementStockAtomically(id, tenantId, qty, OffsetDateTime.now());
    }

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ProductEntity p SET p.stock = p.stock + :qty, p.updatedAt = :updatedAt WHERE p.id = :id AND p.tenantId = :tenantId")
    int incrementStockAtomically(
            @Param("id") UUID id,
            @Param("tenantId") String tenantId,
            @Param("qty") int qty,
            @Param("updatedAt") OffsetDateTime updatedAt
    );

    default int incrementStockAtomically(UUID id, String tenantId, int qty) {
        return incrementStockAtomically(id, tenantId, qty, OffsetDateTime.now());
    }
}
