-- ============================================================================
-- V26: Corrección de saltos de línea literales (\n) en checkout_prompts,
-- eliminación de oferta proactiva de factura RTN en CONFIRM_SUMMARY
-- y normalización de textos en BD.
-- ============================================================================

-- 1. Convertir cualquier secuencia literal '\n' almacenada en checkout_prompts a salto de línea real
UPDATE checkout_prompts
SET prompt_text = replace(replace(prompt_text, E'\\r\\n', chr(10)), E'\\n', chr(10)),
    updated_at = NOW()
WHERE prompt_text LIKE E'%\\n%';

-- 2. Actualizar CONFIRM_SUMMARY para no ofrecer factura con RTN proactivamente y usar saltos reales
UPDATE checkout_prompts
SET prompt_text = E'Resumen de tu pedido listo para confirmar:\n- Producto: {producto} ({cantidad})\n- Total: {total} (Envío gratis)\n- Cliente: {nombre} | Tel: {telefono}{nota_whatsapp}\n- Entrega estimada ({ventana}): {direccion}{factura}\n\nEscribe Confirmar para registrar tu pedido.',
    updated_at = NOW()
WHERE step_key = 'CONFIRM_SUMMARY';
