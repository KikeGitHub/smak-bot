-- V33: Agregar aviso preventivo oficial de entrega COD (Cargo Expreso) en FINAL_CONFIRMATION
-- y limpiar imagen real cruzada (real_art0006_0.jpg de estantería) en ART0004 (Silla Miles Café).

INSERT INTO checkout_prompts (tenant_id, step_key, label, prompt_text)
VALUES (
    'smak',
    'FINAL_CONFIRMATION',
    'Confirmación final de pedido registrado',
    E'Muchas gracias, {nombre}. Tu pedido {orden} ha quedado registrado.\n\n- Producto: {cantidad} de {producto}\n- Total a pagar contra entrega: {total} (Envío gratis)\n- Dirección: {direccion}\n- Teléfono: {telefono}{nota_whatsapp}\n- Entrega estimada: {ventana}\n\nAviso importante para tu entrega:\n- El tiempo de {ventana} es aproximado y depende de la ruta de Cargo Expreso (no se maneja día ni hora exacta).\n- Por favor mantente pendiente de tu teléfono, ya que el repartidor de Cargo Expreso te llamará antes de llegar.\n- Te recomendamos tener el efectivo listo (o encargarlo con alguien de confianza en casa si vas a salir) para recibir tu pedido sin inconvenientes.\n\nCualquier consulta sobre tu envío, escríbenos por este mismo chat.'
)
ON CONFLICT (tenant_id, step_key) DO UPDATE
SET prompt_text = EXCLUDED.prompt_text,
    updated_at = NOW();

-- Limpiar foto real cruzada de estantería (real_art0006_0.jpg) dentro de ART0004 (Silla Miles Café),
-- conservando únicamente sus fotos reales legítimas.
UPDATE products
SET real_images = COALESCE(
    (
        SELECT jsonb_agg(elem)
        FROM jsonb_array_elements_text(COALESCE(real_images, '[]'::jsonb)) AS elem
        WHERE elem NOT ILIKE '%real_art0006_%'
    ),
    '[]'::jsonb
)
WHERE tenant_id = 'smak'
  AND sku = 'ART0004'
  AND real_images::text ILIKE '%real_art0006_%';
