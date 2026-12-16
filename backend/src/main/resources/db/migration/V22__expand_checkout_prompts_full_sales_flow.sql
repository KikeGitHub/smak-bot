-- V22: Ampliación del Flujo de Confirmación de Compra editable (17 pasos completos del flujo de ventas)

INSERT INTO checkout_prompts (tenant_id, step_key, label, prompt_text)
VALUES
    ('smak', 'GREETING', 'Saludo inicial del bot',
     'Hola, ¿en qué puedo ayudarte?'),
    ('smak', 'START_PURCHASE', 'Confirmación al iniciar compra',
     'Con gusto, tenemos disponible {producto} a {precio} (precio fijo con envío gratis en Honduras y pago contra entrega).'),
    ('smak', 'MULTI_UNIT_QUOTE', 'Confirmación de cantidad y total',
     'Perfecto, anotamos {cantidad} de {producto} (total {total} con envío gratis y pago contra entrega).'),
    ('smak', 'INVALID_NAME', 'Nombre incompleto (sin apellido)',
     'Para registrar tu pedido necesito tu nombre completo (nombre y al menos un apellido, por ejemplo: Carlos Mendoza):'),
    ('smak', 'INVALID_PHONE', 'Teléfono inválido (formato 8 dígitos)',
     'Por favor indícanos un número telefónico válido de 8 dígitos en Honduras (ejemplo: 9800-8559). Si solo recibe llamadas por WhatsApp, avísanos para indicarlo en la guía:'),
    ('smak', 'ASK_RTN', 'Pedir RTN (14 dígitos)',
     'Por favor indícanos tu número de RTN de Honduras (14 dígitos numéricos, ejemplo: 08011990123456):'),
    ('smak', 'ASK_BUSINESS_NAME', 'Pedir Razón Social para factura',
     'RTN registrado ({rtn}). ¿Cuál es el Nombre o Razón Social de la empresa para la factura?'),
    ('smak', 'FINAL_CONFIRMATION', 'Confirmación final de pedido registrado',
     'Muchas gracias, {nombre}. Tu pedido {orden} ha quedado registrado.\n\n- Producto: {cantidad} de {producto}\n- Total a pagar contra entrega: {total} (Envío gratis)\n- Dirección: {direccion}\n- Teléfono: {telefono}{nota_whatsapp}\n- Entrega estimada: {ventana}\n\nCualquier consulta sobre tu envío, escríbenos por este mismo chat.'),
    ('smak', 'WHOLESALE_HANDOVER', 'Traslado a especialista de mayoreo',
     'Con gusto te ayudamos con tu pedido de {cantidad} de {producto}. Por tratarse de esa cantidad, voy a comunicarte directamente con un especialista de mayoreo por este mismo chat para coordinar todos los detalles contigo. En breve te responderán.'),
    ('smak', 'ASK_CANCEL_REASON', 'Pedir motivo de cancelación',
     'Con gusto te ayudo a cancelar tu pedido {orden} ({producto}).\n\nPor favor indícame brevemente el motivo de la cancelación para registrarlo en nuestro sistema:'),
    ('smak', 'DISPATCH_NOTIFICATION', 'Mensaje de despacho con guía CAEX',
     'Hola {nombre}, tu pedido {orden} ha sido despachado por Cargo Expreso.\nNúmero de guía: {guia}.{observacion}\nPuedes consultar el estado de tu envío con nosotros en cualquier momento.')
ON CONFLICT (tenant_id, step_key) DO NOTHING;
