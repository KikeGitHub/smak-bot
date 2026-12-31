-- V35: Configuración de marketing (GA4/Meta Pixel/Google Ads), atribución UTM y control de consumo mensual de IA por tenant

CREATE TABLE IF NOT EXISTS tenant_marketing_configs (
    tenant_id VARCHAR(50) PRIMARY KEY REFERENCES tenants(id) ON DELETE CASCADE,
    google_analytics_id VARCHAR(64),
    meta_pixel_id VARCHAR(64),
    google_ads_id VARCHAR(64),
    tracking_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    consent_required BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS marketing_attributions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id VARCHAR(50) NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    session_id VARCHAR(150) NOT NULL,
    utm_source VARCHAR(120),
    utm_medium VARCHAR(120),
    utm_campaign VARCHAR(180),
    utm_content VARCHAR(180),
    utm_term VARCHAR(180),
    landing_page TEXT,
    referrer TEXT,
    fbclid VARCHAR(180),
    gclid VARCHAR(180),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_marketing_attr_tenant_session
    ON marketing_attributions(tenant_id, session_id);

CREATE TABLE IF NOT EXISTS tenant_monthly_usage (
    tenant_id VARCHAR(50) NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    year_month VARCHAR(7) NOT NULL,
    prompt_tokens BIGINT NOT NULL DEFAULT 0,
    completion_tokens BIGINT NOT NULL DEFAULT 0,
    total_tokens BIGINT NOT NULL DEFAULT 0,
    conversations_count BIGINT NOT NULL DEFAULT 0,
    whatsapp_messages_count BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (tenant_id, year_month)
);
