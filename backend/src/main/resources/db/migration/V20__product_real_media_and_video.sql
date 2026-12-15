-- ============================================================================
-- V20: Soporte para Fotos Reales (máx. 3) y Video Real (máx. 1) por producto
-- ============================================================================

ALTER TABLE products
    ADD COLUMN IF NOT EXISTS real_images JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS real_video_url TEXT;
