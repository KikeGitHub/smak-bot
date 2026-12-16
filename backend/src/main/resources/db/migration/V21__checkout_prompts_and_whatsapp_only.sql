-- V21: Observaciones de envío (solo WhatsApp) en órdenes + Flujo de compra editable por tenant

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS whatsapp_only BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS shipping_notes TEXT;

CREATE TABLE IF NOT EXISTS checkout_prompts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id VARCHAR(64) NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    step_key VARCHAR(40) NOT NULL,
    label VARCHAR(120) NOT NULL,
    prompt_text TEXT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_checkout_prompts_tenant_step UNIQUE (tenant_id, step_key)
);

CREATE INDEX IF NOT EXISTS idx_checkout_prompts_tenant ON checkout_prompts(tenant_id);

-- Semilla inicial de textos editables del flujo de compra para SMAK (sin mención a GPS, con aviso de solo-WhatsApp)
INSERT INTO checkout_prompts (tenant_id, step_key, label, prompt_text)
VALUES
    ('smak', 'ASK_NAME', 'Pedir nombre completo',
     'Para apartar tu {producto}, ¿cuál es tu nombre completo (nombre y apellido)?'),
    ('smak', 'ASK_QUANTITY', 'Pedir cantidad',
     'Gracias, {nombre}. ¿Cuántas unidades de {producto} deseas ordenar? (Ejemplo: 1, 2):'),
    ('smak', 'ASK_ADDRESS', 'Pedir dirección de entrega',
     'Anotado. ¿A dónde te lo enviamos? Escríbenos tu dirección como se la explicarías al repartidor, incluyendo tu ciudad o municipio (o el nombre de la Agencia Cargo Expreso si prefieres recogerlo):'),
    ('smak', 'ASK_PHONE', 'Pedir número telefónico',
     'Dirección registrada. ¿A qué número telefónico de 8 dígitos te contactará Cargo Expreso? Si ese número solo recibe llamadas por WhatsApp, avísanos para dejarlo indicado en tu guía.'),
    ('smak', 'MODIFY_PROMPT', 'Preguntar qué dato modificar',
     'Con gusto actualizamos tu pedido. ¿Qué dato deseas cambiar? Puedes indicarme Nombre, Cantidad, Dirección o Teléfono (por ejemplo: "Cambiar dirección a..." o "Quiero 2 unidades"):'),
    ('smak', 'CONFIRM_SUMMARY', 'Resumen antes de confirmar',
     'Resumen de tu pedido listo para confirmar:\n- Producto: {producto} ({cantidad})\n- Total: {total} (Envío gratis)\n- Cliente: {nombre} | Tel: {telefono}{nota_whatsapp}\n- Entrega estimada ({ventana}): {direccion}{factura}\n\nEscribe Confirmar para registrar tu pedido (o dime si necesitas factura con RTN).')
ON CONFLICT (tenant_id, step_key) DO NOTHING;
