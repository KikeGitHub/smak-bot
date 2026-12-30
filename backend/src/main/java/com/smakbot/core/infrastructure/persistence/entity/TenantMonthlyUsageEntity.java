package com.smakbot.core.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "tenant_monthly_usage")
public class TenantMonthlyUsageEntity {

    @EmbeddedId
    private UsageId id;

    @Column(name = "prompt_tokens", nullable = false)
    private long promptTokens = 0L;

    @Column(name = "completion_tokens", nullable = false)
    private long completionTokens = 0L;

    @Column(name = "total_tokens", nullable = false)
    private long totalTokens = 0L;

    @Column(name = "conversations_count", nullable = false)
    private long conversationsCount = 0L;

    @Column(name = "whatsapp_messages_count", nullable = false)
    private long whatsappMessagesCount = 0L;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public TenantMonthlyUsageEntity() {}

    public TenantMonthlyUsageEntity(String tenantId, String yearMonth) {
        this.id = new UsageId(tenantId, yearMonth);
    }

    @PrePersist
    @PreUpdate
    public void touch() {
        updatedAt = OffsetDateTime.now();
    }

    public UsageId getId() { return id; }
    public void setId(UsageId id) { this.id = id; }
    public long getPromptTokens() { return promptTokens; }
    public void setPromptTokens(long promptTokens) { this.promptTokens = promptTokens; }
    public long getCompletionTokens() { return completionTokens; }
    public void setCompletionTokens(long completionTokens) { this.completionTokens = completionTokens; }
    public long getTotalTokens() { return totalTokens; }
    public void setTotalTokens(long totalTokens) { this.totalTokens = totalTokens; }
    public long getConversationsCount() { return conversationsCount; }
    public void setConversationsCount(long conversationsCount) { this.conversationsCount = conversationsCount; }
    public long getWhatsappMessagesCount() { return whatsappMessagesCount; }
    public void setWhatsappMessagesCount(long whatsappMessagesCount) { this.whatsappMessagesCount = whatsappMessagesCount; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }

    @Embeddable
    public static class UsageId implements Serializable {
        @Column(name = "tenant_id", length = 50, nullable = false)
        private String tenantId;

        @Column(name = "year_month", length = 7, nullable = false)
        private String yearMonth;

        public UsageId() {}

        public UsageId(String tenantId, String yearMonth) {
            this.tenantId = tenantId;
            this.yearMonth = yearMonth;
        }

        public String getTenantId() { return tenantId; }
        public void setTenantId(String tenantId) { this.tenantId = tenantId; }
        public String getYearMonth() { return yearMonth; }
        public void setYearMonth(String yearMonth) { this.yearMonth = yearMonth; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof UsageId that)) return false;
            return Objects.equals(tenantId, that.tenantId) && Objects.equals(yearMonth, that.yearMonth);
        }

        @Override
        public int hashCode() {
            return Objects.hash(tenantId, yearMonth);
        }
    }
}
