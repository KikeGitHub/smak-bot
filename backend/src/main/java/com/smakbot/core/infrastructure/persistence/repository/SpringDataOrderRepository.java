package com.smakbot.core.infrastructure.persistence.repository;

import com.smakbot.core.infrastructure.persistence.entity.OrderEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SpringDataOrderRepository extends JpaRepository<OrderEntity, UUID> {
    List<OrderEntity> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    Optional<OrderEntity> findByTenantIdAndId(String tenantId, UUID id);
    long countByTenantId(String tenantId);
    long countByTenantIdAndStatusIgnoreCase(String tenantId, String status);
    boolean existsByOrderNumber(String orderNumber);

    @Query("SELECT COUNT(o) FROM OrderEntity o WHERE o.tenantId = :tenantId AND o.scheduledDeliveryDate = :date AND UPPER(COALESCE(o.status, '')) <> 'CANCELADO'")
    long countActiveByTenantIdAndScheduledDate(@Param("tenantId") String tenantId, @Param("date") java.time.LocalDate date);

    @Query("SELECT COALESCE(SUM(o.total), 0) FROM OrderEntity o WHERE o.tenantId = :tenantId AND UPPER(COALESCE(o.status, '')) <> 'CANCELADO'")
    java.math.BigDecimal sumConfirmedRevenueByTenantId(@Param("tenantId") String tenantId);

    @Query("SELECT MAX(o.createdAt) FROM OrderEntity o WHERE o.tenantId = :tenantId")
    java.time.OffsetDateTime findLastOrderAtByTenantId(@Param("tenantId") String tenantId);

    @Query("SELECT o FROM OrderEntity o WHERE o.tenantId = :tenantId AND (UPPER(o.orderNumber) = UPPER(:code) OR UPPER(o.trackingNumber) = UPPER(:code))")
    Optional<OrderEntity> findByTenantIdAndNumberOrTracking(@Param("tenantId") String tenantId, @Param("code") String code);

    @Query("""
           SELECT o FROM OrderEntity o
           WHERE o.tenantId = :tenantId
             AND (
                 (:sourceSessionId <> '' AND o.sourceSessionId = :sourceSessionId)
                 OR (:phoneSuffix <> '' AND LENGTH(:phoneSuffix) >= 8
                     AND REPLACE(REPLACE(REPLACE(COALESCE(o.customerPhone, ''), '-', ''), ' ', ''), '+', '') LIKE CONCAT('%', :phoneSuffix))
             )
           ORDER BY o.createdAt DESC
           """)
    List<OrderEntity> findRecentForCustomer(
            @Param("tenantId") String tenantId,
            @Param("sourceSessionId") String sourceSessionId,
            @Param("phoneSuffix") String phoneSuffix
    );
}
