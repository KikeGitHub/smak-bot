package com.smakbot.core.infrastructure.persistence.repository;

import com.smakbot.core.infrastructure.persistence.entity.CheckoutPromptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataCheckoutPromptRepository extends JpaRepository<CheckoutPromptEntity, UUID> {
    List<CheckoutPromptEntity> findByTenantIdOrderByStepKeyAsc(String tenantId);
    Optional<CheckoutPromptEntity> findByTenantIdAndStepKey(String tenantId, String stepKey);
}
