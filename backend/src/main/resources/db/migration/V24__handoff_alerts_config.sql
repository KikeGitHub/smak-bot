-- =========================================================================
-- V24: Configuración multi-tenant de alertas de Handoff Humano en Tiempo Real
-- =========================================================================

ALTER TABLE whatsapp_configs
    ADD COLUMN IF NOT EXISTS sales_alert_phone VARCHAR(30),
    ADD COLUMN IF NOT EXISTS handoff_alert_enabled BOOLEAN NOT NULL DEFAULT TRUE;

-- Por defecto para los tenants existentes de Honduras (SMAK)
UPDATE whatsapp_configs
SET sales_alert_phone = '50433062631',
    handoff_alert_enabled = TRUE
WHERE tenant_id IN ('smak', 'tenant-hn-muebles')
  AND (sales_alert_phone IS NULL OR TRIM(sales_alert_phone) = '');
