-- V34: Campos opcionales en orders para pedidos programados, personalizados, envío por zona y anticipo
-- 100% aditivo: las órdenes de SMAK siguen funcionando exactamente igual (valores por defecto en 0 / NULL)

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS scheduled_delivery_date DATE;

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS scheduled_delivery_slot VARCHAR(60);

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS shipping_cost NUMERIC(12,2) NOT NULL DEFAULT 0;

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS deposit_amount NUMERIC(12,2) NOT NULL DEFAULT 0;

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS custom_message TEXT;

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS reference_image_url TEXT;

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS custom_attributes JSONB NOT NULL DEFAULT '{}'::jsonb;

CREATE INDEX IF NOT EXISTS idx_orders_tenant_scheduled_date
    ON orders(tenant_id, scheduled_delivery_date);
