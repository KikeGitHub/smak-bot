package com.smakbot.core.infrastructure.persistence.repository;

import com.smakbot.core.infrastructure.persistence.entity.MarketingAttributionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataMarketingAttributionRepository extends JpaRepository<MarketingAttributionEntity, UUID> {
    Optional<MarketingAttributionEntity> findTopByTenantIdAndSessionIdOrderByCreatedAtDesc(String tenantId, String sessionId);
    List<MarketingAttributionEntity> findTop100ByTenantIdOrderByCreatedAtDesc(String tenantId);
}
