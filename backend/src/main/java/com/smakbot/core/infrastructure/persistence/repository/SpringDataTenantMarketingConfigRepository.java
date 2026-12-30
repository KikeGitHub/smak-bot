package com.smakbot.core.infrastructure.persistence.repository;

import com.smakbot.core.infrastructure.persistence.entity.TenantMarketingConfigEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataTenantMarketingConfigRepository extends JpaRepository<TenantMarketingConfigEntity, String> {
}
