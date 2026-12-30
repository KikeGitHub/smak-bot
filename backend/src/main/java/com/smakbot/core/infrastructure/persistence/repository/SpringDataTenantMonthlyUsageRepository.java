package com.smakbot.core.infrastructure.persistence.repository;

import com.smakbot.core.infrastructure.persistence.entity.TenantMonthlyUsageEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SpringDataTenantMonthlyUsageRepository
        extends JpaRepository<TenantMonthlyUsageEntity, TenantMonthlyUsageEntity.UsageId> {
    List<TenantMonthlyUsageEntity> findByIdTenantIdOrderByIdYearMonthDesc(String tenantId);
}
