-- ============================================================================
-- V23: Coherencia y calidez de vendedor SMAK Honduras (trato cercano de "tú",
-- texto plano directo sin emojis ni negritas), expansión de sinónimos/frases
-- de Forza e Identidad del asesor en BD.
-- ============================================================================

-- 1. Afinar persona y políticas del tenant hacia trato cercano ("tú"), directo y sin emojis
UPDATE tenants
SET bot_persona = 'Eres el asesor comercial oficial de SMAK Muebles en Honduras. Atiendes con calidez, sencillez y cercanía (trato de tú), con respuestas breves y directas en texto plano, sin emojis/emoticones, sin negritas/asteriscos, sin "Fíjate que", sin "cancelas" para pagos y sin mostrar códigos SKU.',
    updated_at = CURRENT_TIMESTAMP
WHERE id IN ('smak', 'tenant-hn-muebles');

-- 2. Reforzar regla de Forza / Paqueterías externas con variantes coloquiales y respuesta directa que inicia con "No..."
UPDATE bot_rules
SET response = 'No trabajamos con Forza ni otra paquetería; realizamos todos los envíos únicamente por Cargo Expreso, totalmente gratis hasta tu domicilio o agencia y pagas al recibir.',
    training_phrases = '["entregas con forza","entrega con forza","envios con forza","envio con forza","mandan con forza","trabajan con forza","envias con forza","entregas por forza","haces envios por forza","hacen envios por forza","envian por forza","mandan por forza","otra paqueteria","haces envios por forza u otra paqueteria","pueden mandar por forza","usan forza","forza","forsa","mandan por otra paqueteria","envian por caex o forza","usan fedex","trabajan con otra paqueteria","usan dhl","servientrega"]'::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE id IN ('rule-forza', 'rule-envios-forza', 'tenant-hn-muebles-rule-forza')
   OR name ILIKE '%Forza%';

-- 3. Regla editable en BD para identidad del asistente ("Eres una IA", "Eres un bot", etc.)
INSERT INTO bot_rules (id, tenant_id, name, category, type, enabled, training_phrases, response, created_at, updated_at)
VALUES
    ('rule-identidad-asesor', 'smak', 'Identidad del Asesor (IA / Persona)', 'Atención', 'FAQ', true,
     '["eres una ia","eres ia","eres un bot","eres bot","eres un robot","eres robot","hablo con un robot","hablo con una maquina","eres persona real","eres humano o bot","quien me atiende","eres inteligencia artificial"]'::jsonb,
     'Soy el asesor comercial virtual de SMAK Muebles en Honduras, con gusto te ayudo con precios, medidas, fotos y tu pedido. ¿Qué mueble o duda te gustaría consultar?',
     CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('tenant-hn-muebles-rule-identidad-asesor', 'tenant-hn-muebles', 'Identidad del Asesor (IA / Persona)', 'Atención', 'FAQ', true,
     '["eres una ia","eres ia","eres un bot","eres bot","eres un robot","eres robot","hablo con un robot","hablo con una maquina","eres persona real","eres humano o bot","quien me atiende","eres inteligencia artificial"]'::jsonb,
     'Soy el asesor comercial virtual de SMAK Muebles en Honduras, con gusto te ayudo con precios, medidas, fotos y tu pedido. ¿Qué mueble o duda te gustaría consultar?',
     CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (id) DO UPDATE
SET training_phrases = EXCLUDED.training_phrases,
    response = EXCLUDED.response,
    updated_at = CURRENT_TIMESTAMP;

-- 4. Enriquecer diccionario de sinónimos para coloquialismos hondureños y variantes de envío/identidad
UPDATE synonyms
SET words = '["entrega","entregas","entregan","despacho","flete","cargo expreso","encomienda","paqueteria","transportadora","domicilio","reparto","envios","cuanto tardan","cuando llega","tiempo de entrega","cobertura","a mi casa","a mi puerta","cuanto tiempo tarda","envian a","entregan en","envio gratis","flete gratis","venir a dejar","venirme a dejar","cuanto cobran de envio","precio de envio","costo de envio","envian a todo el pais"]'::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE tenant_id IN ('smak', 'tenant-hn-muebles')
  AND concept = 'envio';
