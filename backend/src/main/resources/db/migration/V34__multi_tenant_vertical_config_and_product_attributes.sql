-- V33: Parametrización multi-tenant por vertical, zonas de entrega, capacidad diaria y atributos variables de producto
-- 100% aditivo: conserva intacto el comportamiento actual de SMAK (country='HN', currency='HNL', vertical='RETAIL_COD')

ALTER TABLE tenants
    ADD COLUMN IF NOT EXISTS vertical VARCHAR(40) NOT NULL DEFAULT 'RETAIL_COD';

ALTER TABLE tenants
    ADD COLUMN IF NOT EXISTS delivery_zones_json JSONB;

ALTER TABLE tenants
    ADD COLUMN IF NOT EXISTS deposit_percent INT NOT NULL DEFAULT 0;

ALTER TABLE tenants
    ADD COLUMN IF NOT EXISTS max_daily_orders INT;

ALTER TABLE tenants
    ADD COLUMN IF NOT EXISTS min_lead_days INT NOT NULL DEFAULT 0;

ALTER TABLE tenants
    ADD COLUMN IF NOT EXISTS default_carrier VARCHAR(80) DEFAULT 'Cargo Expreso';

ALTER TABLE tenants
    ADD COLUMN IF NOT EXISTS privacy_policy_url TEXT;

ALTER TABLE tenants
    ADD COLUMN IF NOT EXISTS plan_tier VARCHAR(30) NOT NULL DEFAULT 'PRO';

ALTER TABLE tenants
    ADD COLUMN IF NOT EXISTS monthly_token_limit BIGINT;

ALTER TABLE products
    ADD COLUMN IF NOT EXISTS vertical_attributes JSONB NOT NULL DEFAULT '{}'::jsonb;
