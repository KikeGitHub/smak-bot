-- V30: Quitar mención proactiva de "para pedidos de hasta 4 piezas" / "de 1 a 4 piezas" en respuestas de precio
-- Solo se mencionará mayoreo cuando el cliente solicite más de 4 unidades (5+) o pregunte expresamente por mayoreo.

UPDATE bot_rules
SET response = REPLACE(response, ' para pedidos de hasta 4 piezas', ''),
    updated_at = NOW()
WHERE response ILIKE '%para pedidos de hasta 4 piezas%';

UPDATE bot_rules
SET response = REPLACE(response, ' para pedidos de 1 a 4 piezas', ''),
    updated_at = NOW()
WHERE response ILIKE '%para pedidos de 1 a 4 piezas%';

UPDATE tenants
SET bot_persona = REPLACE(
        REPLACE(
            bot_persona,
            'Para productos individuales que no sean SET, el precio es estrictamente fijo y final de 1 a 4 piezas. PROHIBIDO ofrecer rebajas, descuentos o sugerir especialista de mayoreo para pedidos de 1 a 4 piezas.',
            'El precio publicado es fijo y final; no ofrecemos rebajas ni descuentos adicionales. PROHIBIDO mencionar "hasta 4 piezas", "hasta 4 productos" o "de 1 a 4 unidades" en respuestas iniciales o de precio; solo menciona la política de mayoreo si el cliente pide 5 o más unidades (o 2+ sets) o pregunta expresamente por mayoreo.'
        ),
        'PRECIOS FIJOS HASTA 4 PIEZAS',
        'PRECIOS FIJOS'
    ),
    updated_at = NOW()
WHERE id = 'smak' AND bot_persona IS NOT NULL;
