-- ============================================================================
-- V27: Consolidación limpia de los 6 productos (ART* en producción vs SKM/ZGS)
-- y ampliación de frases de entrenamiento de la regla de Islas de la Bahía.
--
-- 1) Si un tenant ya maneja SKUs oficiales ART* (ej. 'smak' en producción),
--    se conservan sus precios reales, se sincronizan imágenes completas de
--    smakstore.com, descripciones completas, keywords y stock = 10, y se
--    desactivan (is_active = FALSE) los 6 duplicados heredados SKM/ZGS/ZGB/ZGF/ZGM.
-- 2) Se agregan variantes singulares/plurales ("envios a isla", "envio a isla",
--    "a la isla", "guanaja", "islas") a rule-islands para evitar respuestas
--    incorrectas sobre envíos a Islas de la Bahía.
-- ============================================================================

-- 1. Copiar galería completa Wix, descripción completa, keywords enriquecidas y stock = 10
--    desde cada SKU de V25 hacia su SKU ART* oficial (conservando el sale_price real del ART*).
UPDATE products AS art
SET description = dup.description,
    images      = dup.images,
    colors      = dup.colors,
    keywords    = dup.keywords,
    stock       = 10,
    is_active   = TRUE,
    updated_at  = CURRENT_TIMESTAMP
FROM products AS dup
WHERE art.tenant_id = dup.tenant_id
  AND (
      (art.sku = 'ART0003' AND dup.sku = 'SKM-956-CA-NE') OR
      (art.sku = 'ART0005' AND dup.sku = 'SKM-959-CA-NE') OR
      (art.sku = 'ART0007' AND dup.sku = 'ZGM-032-NENE')  OR
      (art.sku = 'ART0010' AND dup.sku = 'ZGB-146-NM')    OR
      (art.sku = 'ART0012' AND dup.sku = 'ZGF-503')       OR
      (art.sku = 'ART0013' AND dup.sku = 'ZGS-622')
  );

-- 2. Desactivar los 6 SKUs duplicados ÚNICAMENTE en tenants donde exista su par ART* activo
UPDATE products AS dup
SET is_active  = FALSE,
    updated_at = CURRENT_TIMESTAMP
WHERE EXISTS (
    SELECT 1
    FROM products AS art
    WHERE art.tenant_id = dup.tenant_id
      AND art.is_active = TRUE
      AND (
          (art.sku = 'ART0003' AND dup.sku = 'SKM-956-CA-NE') OR
          (art.sku = 'ART0005' AND dup.sku = 'SKM-959-CA-NE') OR
          (art.sku = 'ART0007' AND dup.sku = 'ZGM-032-NENE')  OR
          (art.sku = 'ART0010' AND dup.sku = 'ZGB-146-NM')    OR
          (art.sku = 'ART0012' AND dup.sku = 'ZGF-503')       OR
          (art.sku = 'ART0013' AND dup.sku = 'ZGS-622')
      )
);

-- 3. Ampliar training_phrases de la regla de Islas de la Bahía (singular/plural y errores frecuentes)
UPDATE bot_rules
SET training_phrases = '[
    "envios a isla",
    "envio a isla",
    "envios a islas",
    "envio a islas",
    "envian a isla",
    "envian a islas",
    "envian a roatan",
    "envios a roatan",
    "envio a roatan",
    "a la isla",
    "a las islas",
    "islas de la bahia",
    "isla de la bahia",
    "envian a islas de la bahia",
    "entregas en roatan utila o isla de la bahia",
    "envios a ceiba",
    "entregan en el muelle",
    "hacen envios a guanaja",
    "guanaja",
    "utila",
    "roatan",
    "muelle de cabotaje",
    "muelle de la ceiba",
    "ferry galaxy",
    "ferry galaxy wave",
    "utila dream",
    "cuanto a roatan"
]'::jsonb,
    enabled = TRUE,
    updated_at = CURRENT_TIMESTAMP
WHERE id IN ('rule-islands', 'tenant-hn-muebles-rule-islands');
