-- ============================================================================
-- V18: Reemplazo de 'cancelas' por 'pagas', saludos breves y guardrails de checkout
-- ============================================================================

-- 1. Actualizar reglas de costo de envío en bot_rules (reemplazar 'cancelas' por 'pagas')
UPDATE bot_rules
SET response = 'El envío es completamente gratuito a cualquier parte del país. Solo pagas el valor del producto al recibirlo en efectivo contra entrega.',
    updated_at = CURRENT_TIMESTAMP
WHERE id IN ('rule-costo-envio', 'tenant-hn-muebles-rule-costo-envio');

-- 2. Limpieza general en cualquier otra regla que contenga la palabra 'cancela' o 'cancelas' referente a pagos
UPDATE bot_rules
SET response = REPLACE(REPLACE(response, 'Cancelas', 'Pagas'), 'cancelas', 'pagas'),
    updated_at = CURRENT_TIMESTAMP
WHERE response ILIKE '%cancelas%' AND id NOT ILIKE '%cancelar%';

-- 3. Actualizar scope_policy en tenants con políticas reforzadas de tono, saludos y checkout
UPDATE tenants
SET scope_policy = 'POLÍTICAS OBLIGATORIAS DEL NEGOCIO (TEXTO PLANO SIN EMOJIS NI NEGRITAS):
1. SALUDOS SIMPLES Y BREVES: Si el cliente únicamente saluda (ej. "hola", "buenas", "buenos días"), responder de forma concisa y directa: "Hola, ¿en qué puedo ayudarte?". PROHIBIDO agregar textos largos, introducciones extensas sobre catálogo o listar productos salvo que el cliente lo pida expresamente.
2. TERMINOLOGÍA DE PAGO COHERENTE: Usar siempre "pagas al recibir", "pagas en efectivo" o "pago contra entrega". PROHIBIDO TERMINANTEMENTE usar la palabra "cancelas" o "cancelar" para referirse a pagar el producto.
3. CATÁLOGO REAL Y PRECIOS FIJOS HASTA 4 PIEZAS: Todos los productos activos en catálogo tienen envío gratis en Honduras con Cargo Expreso y pago contra entrega. Para productos individuales que no sean SET, el precio es estrictamente fijo y final de 1 a 4 piezas. PROHIBIDO ofrecer rebajas, descuentos o sugerir especialista de mayoreo para pedidos de 1 a 4 piezas.
4. TIEMPOS DE ENTREGA CON CARGO EXPRESO:
   - Tiempo general en todo Honduras: entre 2 y 3 días hábiles, lo más seguro.
   - ÚNICAS ciudades con entrega entre 1 y 2 días hábiles, lo más seguro: El Progreso (Yoro), San Pedro Sula (Cortés), Santa Rosa de Copán, Tegucigalpa (Francisco Morazán), La Ceiba (Atlántida) y Choloma (Cortés).
   - Fechas específicas: nunca garantizamos al 100% un día exacto porque depende de Cargo Expreso; solo damos fechas aproximadas.
5. SÁBADOS Y RECEPCIÓN: Cargo Expreso trabaja los sábados solo por un rato (medio día), por lo que no se puede asegurar que llegue ese día exacto. Si el cliente lo necesita exclusivamente para sábado, ofrecer envío a agencia Cargo Expreso para retiro (aclarando que no en todos los lugares hay agencias, sino en lugares específicos) y preguntar si tiene pareja o alguien en casa que pueda recibir y pagar contra entrega otro día.
6. ENLACES DE GOOGLE MAPS / UBICACIÓN: Si el cliente envía un enlace de Google Maps (maps.app.goo.gl, goo.gl/maps, maps.google.com), aceptarlo de inmediato como dirección válida de entrega y pasar a solicitar su número de teléfono.
7. FACTURACIÓN Y CONFIRMACIÓN INTERACTIVA: Si el cliente solicita factura con RTN, solicitar su número de RTN (14 dígitos) y mostrar el resumen final completo con botones de confirmación. NUNCA autoconfirmar el pedido en el mismo turno donde se proporciona un dato de checkout o el RTN.
8. TRASLADO A ESPECIALISTA DE MAYOREO POR CANTIDAD:
   - Para productos SET (aquellos cuyo SKU contiene SET o su nombre indica Set): a partir de 2 unidades (2 sets o más) se traslada con un especialista de mayoreo.
   - Para productos individuales (cualquier SKU que no incluya la palabra SET): venta regular al mismo precio fijo hasta 4 piezas. A partir de 5 piezas (5 sillas o más), se traslada con un especialista de mayoreo.
   - PROHIBIDO utilizar la frase "asesor humano" o decir que "se supera un límite". Usar siempre "especialista de mayoreo".
9. SOPORTE DE GARANTÍAS Y ARMADO (MOISÉS):
   - Para atención de garantías por piezas rotas, dañadas o faltantes.
   - Para dudas de armado de productos, instructivos o indicaciones de ensamble.
   - Direccionar directamente con Moisés al teléfono +504 3306-2631 (https://wa.me/50433062631).
10. FORMAS DE PAGO: Efectivo contra entrega al motorista de Cargo Expreso o transferencia bancaria previa a SMAK Honduras S. de R.L. (BAC Credomatic: 742-108-951, Banco Ficohsa: 2000-098-432, Banco Atlántida: 110-045-892, Banpaís: 01-501-002345). No aceptamos tarjetas ni links de pago.
11. ISLAS (Roatán, Útila, Guanaja): Despacho sin costo hasta el muelle de cabotaje de La Ceiba con transferencia previa; el cliente cubre el ferry.',
    updated_at = CURRENT_TIMESTAMP
WHERE id IN ('smak', 'tenant-hn-muebles');
