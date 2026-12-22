-- ============================================================================
-- V25: Sincronización de los 6 productos seleccionados desde smakstore.com
-- Imágenes de alta resolución (CDN Wix), descripciones completas reales,
-- precios vigentes en Lempiras (L.) y stock = 10 para cada producto.
-- Mantiene el esquema consolidado por SKU principal de V13 para ambos tenants.
-- ============================================================================

-- 1. Silla Ergonómica Ejecutiva Wynn con Apoya Pies Smak (SKM-956-CA-NE / SKM-956-CA-GR)
INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'smak',
    'SKM-956-CA-NE',
    'Silla Ergonómica Ejecutiva Wynn con Apoya Pies Smak',
    'Disfruta del máximo confort y rendimiento en tu espacio de trabajo o zona de juego con la Silla Gamer Ejecutiva Wynn con Apoya Pies de la marca Smak Office. Este modelo se encuentra disponible en múltiples colores para combinar a la perfección con tu estilo y decoración.
Características Principales
 • Altura regulable mediante gas: Permite ajustar la altura de la silla de forma sencilla y segura.
 • Malla transpirable y asiento de espuma confortable: Materiales diseñados para ofrecer frescura y comodidad prolongada.
 • Apoyo lumbar: Diseñado ergonómicamente para cuidar tu postura durante largas horas.
 • Inclinación deseada: Permite reclinar el respaldo según el nivel de descanso o concentración que necesites.
 • Apoya brazos y cabeza: Brinda un soporte completo para relajar los brazos, el cuello y la cabeza.
 • Apoya pies integrado: Ofrece un extra de comodidad para tus momentos de descanso.',
    3400.00,
    2950.00,
    10,
    '120 × 52 cm',
    '140 kg (Malla de nylon de alta tenacidad)',
    'Negro, Gris',
    'Sillas y Bancos',
    '["silla ergonomica", "wynn", "apoyapies", "oficina", "malla", "negro", "gris", "skm-956-ca-ne", "skm-956-ca-gr", "956"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_e976bd6d652542d28e2fe66832b37b9b~mv2.png", "https://static.wixstatic.com/media/f6ccd1_636ed51dee0044d7b4bda6507f7879cf~mv2.png", "https://static.wixstatic.com/media/f6ccd1_e943065f17b944b29536d3c553106d7d~mv2.png", "https://static.wixstatic.com/media/f6ccd1_ca3bd7f469334d8fa458797bcdecc96c~mv2.png", "https://static.wixstatic.com/media/f6ccd1_732b7144906f43eba6a96408f6d86528~mv2.png", "https://static.wixstatic.com/media/f6ccd1_3eb6c36619604914aa134b3544bc52dd~mv2.png", "https://static.wixstatic.com/media/f6ccd1_28d1a0d8851f4aae849e4cd0c817dec2~mv2.png", "https://static.wixstatic.com/media/f6ccd1_9ee793a9a4884febbc7fe78f42a37fa9~mv2.png", "https://static.wixstatic.com/media/f6ccd1_c57d07c511274e7d9392b4147ba74891~mv2.png"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'tenant-hn-muebles',
    'SKM-956-CA-NE',
    'Silla Ergonómica Ejecutiva Wynn con Apoya Pies Smak',
    'Disfruta del máximo confort y rendimiento en tu espacio de trabajo o zona de juego con la Silla Gamer Ejecutiva Wynn con Apoya Pies de la marca Smak Office. Este modelo se encuentra disponible en múltiples colores para combinar a la perfección con tu estilo y decoración.
Características Principales
 • Altura regulable mediante gas: Permite ajustar la altura de la silla de forma sencilla y segura.
 • Malla transpirable y asiento de espuma confortable: Materiales diseñados para ofrecer frescura y comodidad prolongada.
 • Apoyo lumbar: Diseñado ergonómicamente para cuidar tu postura durante largas horas.
 • Inclinación deseada: Permite reclinar el respaldo según el nivel de descanso o concentración que necesites.
 • Apoya brazos y cabeza: Brinda un soporte completo para relajar los brazos, el cuello y la cabeza.
 • Apoya pies integrado: Ofrece un extra de comodidad para tus momentos de descanso.',
    3400.00,
    2950.00,
    10,
    '120 × 52 cm',
    '140 kg (Malla de nylon de alta tenacidad)',
    'Negro, Gris',
    'Sillas y Bancos',
    '["silla ergonomica", "wynn", "apoyapies", "oficina", "malla", "negro", "gris", "skm-956-ca-ne", "skm-956-ca-gr", "956"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_e976bd6d652542d28e2fe66832b37b9b~mv2.png", "https://static.wixstatic.com/media/f6ccd1_636ed51dee0044d7b4bda6507f7879cf~mv2.png", "https://static.wixstatic.com/media/f6ccd1_e943065f17b944b29536d3c553106d7d~mv2.png", "https://static.wixstatic.com/media/f6ccd1_ca3bd7f469334d8fa458797bcdecc96c~mv2.png", "https://static.wixstatic.com/media/f6ccd1_732b7144906f43eba6a96408f6d86528~mv2.png", "https://static.wixstatic.com/media/f6ccd1_3eb6c36619604914aa134b3544bc52dd~mv2.png", "https://static.wixstatic.com/media/f6ccd1_28d1a0d8851f4aae849e4cd0c817dec2~mv2.png", "https://static.wixstatic.com/media/f6ccd1_9ee793a9a4884febbc7fe78f42a37fa9~mv2.png", "https://static.wixstatic.com/media/f6ccd1_c57d07c511274e7d9392b4147ba74891~mv2.png"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

-- 2. Silla con Apoya Pies Miles Premium Smak (SKM-959-CA-NE / SKM-959-CA-MA)
INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'smak',
    'SKM-959-CA-NE',
    'Silla con Apoya Pies Miles Premium Smak',
    'Disfruta del máximo confort en tu oficina, estudio o espacio de trabajo con la Silla con Apoya Pies Miles Premium de la marca Smak. Este producto se encuentra disponible en múltiples colores para que puedas elegir el que mejor se adapte a tu estilo y decoración.
Características Principales
 • Altura regulable mediante gas: Permite ajustar la altura del asiento de manera cómoda y precisa.
 • Confort superior: Cuenta con un asiento de espuma confortable y un elegante tapizado de ecocuero.
 • Apoya pies integrado: Ofrece un soporte adicional para descansar las piernas durante tus momentos de pausa o lectura.
 • Inclinación deseada: Permite reclinar el respaldo para adaptarse a tus necesidades de descanso o concentración.',
    3800.00,
    3390.00,
    10,
    '110 × 55 cm',
    '160 kg (Pistón clase 4 y base de acero cromado)',
    'Negro, Café',
    'Sillas y Bancos',
    '["silla ejecutiva", "sillon", "miles", "apoyapies", "reclinable", "oficina", "negro", "cafe", "marron", "skm-959-ca-ne", "skm-959-ca-ma", "959"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_ab6cf8e2ba824f42bb241f8376366097~mv2.jpeg", "https://static.wixstatic.com/media/f6ccd1_c7e644f2d03540308fc0f9f80a710a5c~mv2.jpeg", "https://static.wixstatic.com/media/f6ccd1_859d5295da6c41bc924b6c717b92df8d~mv2.jpeg", "https://static.wixstatic.com/media/f6ccd1_36dceca5ba4b432fa7c579170315e59e~mv2.jpeg", "https://static.wixstatic.com/media/f6ccd1_9bbd6f3d04784a12a15188c02c4b78ed~mv2.png", "https://static.wixstatic.com/media/f6ccd1_d3624821ed9c43ca9e309957cbe80c02~mv2.png", "https://static.wixstatic.com/media/f6ccd1_2c5eb12f38b642c887f2f4ba4d86e019~mv2.png", "https://static.wixstatic.com/media/f6ccd1_3cc4353424e74c1b8ab843be821a3621~mv2.png"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'tenant-hn-muebles',
    'SKM-959-CA-NE',
    'Silla con Apoya Pies Miles Premium Smak',
    'Disfruta del máximo confort en tu oficina, estudio o espacio de trabajo con la Silla con Apoya Pies Miles Premium de la marca Smak. Este producto se encuentra disponible en múltiples colores para que puedas elegir el que mejor se adapte a tu estilo y decoración.
Características Principales
 • Altura regulable mediante gas: Permite ajustar la altura del asiento de manera cómoda y precisa.
 • Confort superior: Cuenta con un asiento de espuma confortable y un elegante tapizado de ecocuero.
 • Apoya pies integrado: Ofrece un soporte adicional para descansar las piernas durante tus momentos de pausa o lectura.
 • Inclinación deseada: Permite reclinar el respaldo para adaptarse a tus necesidades de descanso o concentración.',
    3800.00,
    3390.00,
    10,
    '110 × 55 cm',
    '160 kg (Pistón clase 4 y base de acero cromado)',
    'Negro, Café',
    'Sillas y Bancos',
    '["silla ejecutiva", "sillon", "miles", "apoyapies", "reclinable", "oficina", "negro", "cafe", "marron", "skm-959-ca-ne", "skm-959-ca-ma", "959"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_ab6cf8e2ba824f42bb241f8376366097~mv2.jpeg", "https://static.wixstatic.com/media/f6ccd1_c7e644f2d03540308fc0f9f80a710a5c~mv2.jpeg", "https://static.wixstatic.com/media/f6ccd1_859d5295da6c41bc924b6c717b92df8d~mv2.jpeg", "https://static.wixstatic.com/media/f6ccd1_36dceca5ba4b432fa7c579170315e59e~mv2.jpeg", "https://static.wixstatic.com/media/f6ccd1_9bbd6f3d04784a12a15188c02c4b78ed~mv2.png", "https://static.wixstatic.com/media/f6ccd1_d3624821ed9c43ca9e309957cbe80c02~mv2.png", "https://static.wixstatic.com/media/f6ccd1_2c5eb12f38b642c887f2f4ba4d86e019~mv2.png", "https://static.wixstatic.com/media/f6ccd1_3cc4353424e74c1b8ab843be821a3621~mv2.png"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

-- 3. Set de Mesas de Centro Nido Smak - Acabado Símil Mármol (ZGM-032-NENE / ZGM-032-DOBL)
INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'smak',
    'ZGM-032-NENE',
    'Set de Mesas de Centro Nido Smak - Acabado Símil Mármol',
    'Renueva tu sala con este elegante y versátil set de dos mesas de la marca Smak. Su diseño moderno y funcionalidad te permiten adaptarlas a cualquier espacio, brindándote una superficie cómoda y estilizada para tu hogar en Honduras.
Características Principales
 • Diseño tipo nido: El set incluye dos mesas redondas de diferentes proporciones que permiten colocar la más pequeña parcialmente debajo de la más grande.
 • Superficie elegante: Ambas mesas cuentan con una superficie clara adornada con vetas, simulando un sofisticado acabado en mármol.
 • Estructura resistente: El soporte está fabricado con una base de metal tubular en un contrastante color negro.
 • Base abierta: La estructura metálica tiene un diseño semi-circular abierto en la parte inferior, lo que hace posible su acomodo en conjunto.
 • Estilo versátil: Por su estética contemporánea, son ideales para colocarse frente a un sofá en el área de la sala de estar.',
    2800.00,
    2450.00,
    10,
    '70×45 cm y 50×38 cm',
    '50 kg por mesa (Acero y cubierta símil mármol)',
    'Blanco, Negro',
    'Muebles y Organización',
    '["mesas de centro", "mesas nido", "marmol", "marmol blanco", "marmol negro", "blanco", "negro", "sala", "doncaster", "zgm-032", "zgm-032-nene", "zgm-032-dobl", "032"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_64b93d3a16c1468cba141776aada33c3~mv2.png", "https://static.wixstatic.com/media/f6ccd1_e91d7101f4414098b49c59675019961d~mv2.png", "https://static.wixstatic.com/media/f6ccd1_e4bb54b9d4694581a13c3d5e45804711~mv2.jpg", "https://static.wixstatic.com/media/f6ccd1_9953fdd6ec7647dfa1c87a690ef4aedd~mv2.jpg", "https://static.wixstatic.com/media/f6ccd1_04d776c508744476b5681289a0b1ac40~mv2.png", "https://static.wixstatic.com/media/f6ccd1_c527d216e44247e7b75941a6e4a4b8c2~mv2.png", "https://static.wixstatic.com/media/f6ccd1_21980b49d9d143e6a73b72e1157afe97~mv2.jpg"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'tenant-hn-muebles',
    'ZGM-032-NENE',
    'Set de Mesas de Centro Nido Smak - Acabado Símil Mármol',
    'Renueva tu sala con este elegante y versátil set de dos mesas de la marca Smak. Su diseño moderno y funcionalidad te permiten adaptarlas a cualquier espacio, brindándote una superficie cómoda y estilizada para tu hogar en Honduras.
Características Principales
 • Diseño tipo nido: El set incluye dos mesas redondas de diferentes proporciones que permiten colocar la más pequeña parcialmente debajo de la más grande.
 • Superficie elegante: Ambas mesas cuentan con una superficie clara adornada con vetas, simulando un sofisticado acabado en mármol.
 • Estructura resistente: El soporte está fabricado con una base de metal tubular en un contrastante color negro.
 • Base abierta: La estructura metálica tiene un diseño semi-circular abierto en la parte inferior, lo que hace posible su acomodo en conjunto.
 • Estilo versátil: Por su estética contemporánea, son ideales para colocarse frente a un sofá en el área de la sala de estar.',
    2800.00,
    2450.00,
    10,
    '70×45 cm y 50×38 cm',
    '50 kg por mesa (Acero y cubierta símil mármol)',
    'Blanco, Negro',
    'Muebles y Organización',
    '["mesas de centro", "mesas nido", "marmol", "marmol blanco", "marmol negro", "blanco", "negro", "sala", "doncaster", "zgm-032", "zgm-032-nene", "zgm-032-dobl", "032"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_64b93d3a16c1468cba141776aada33c3~mv2.png", "https://static.wixstatic.com/media/f6ccd1_e91d7101f4414098b49c59675019961d~mv2.png", "https://static.wixstatic.com/media/f6ccd1_e4bb54b9d4694581a13c3d5e45804711~mv2.jpg", "https://static.wixstatic.com/media/f6ccd1_9953fdd6ec7647dfa1c87a690ef4aedd~mv2.jpg", "https://static.wixstatic.com/media/f6ccd1_04d776c508744476b5681289a0b1ac40~mv2.png", "https://static.wixstatic.com/media/f6ccd1_c527d216e44247e7b75941a6e4a4b8c2~mv2.png", "https://static.wixstatic.com/media/f6ccd1_21980b49d9d143e6a73b72e1157afe97~mv2.jpg"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

-- 4. Grifo Monocomando Extensible de Acero Inoxidable Smak | Negro Mate (ZGB-146-NM / ZGB-146-INOX)
INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'smak',
    'ZGB-146-NM',
    'Grifo Monocomando Extensible de Acero Inoxidable Smak | Negro Mate',
    'Moderniza tu cocina con el Grifo Monocomando Extensible Smak, una combinación perfecta de diseño vanguardista y funcionalidad superior. Su elegante acabado en negro mate le otorga un toque contemporáneo a cualquier lavatrastos, mientras que su manguera extraíble y cuello alto facilitan la limpieza de ollas voluminosas y el lavado diario de tu vajilla con total comodidad.
Características Principales
 • Manguera Extensible Integrada: Permite dirigir el flujo de agua exactamente adonde lo necesitas, llegando a cada rincón del lavatrastos o llenando recipientes fuera de él.
 • 2 Modos de Salida de Agua: Cambia fácilmente entre modo chorro (salida continua e ideal para llenar ollas rápidamente) y modo spray (ducha suave óptima para enjuagar vajilla, frutas y verduras).
 • Rotación Completa de 360°: El cuello gira libremente en todas las direcciones, brindando máxima flexibilidad en lavatrastos de una o dos pozas.
 • Fabricación en Acero Inoxidable: Estructura robusta y duradera, resistente a la corrosión, el óxido y las manchas de agua para un acabado impecable por más tiempo.
 • Manejo Monocomando Práctico: Regula el caudal y la temperatura del agua de forma suave y precisa con una sola mano.
 • Fácil Instalación: Diseñado para montarse de manera rápida y sencilla en conexiones estándar de cocina.',
    1350.00,
    1090.00,
    10,
    '40 × 25.4 cm',
    'Latón macizo y manguera siliconada extraíble',
    'Negro Mate, Gris Inox',
    'Cocina y Baño',
    '["grifo monocomando", "llave lavatrastos", "grifo extensible", "negro mate", "gris inox", "inox", "acero inoxidable", "todd", "zgb-146-nm", "zgb-146-inox", "146"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_f837bab47cfe4210a6faec455b7a1db2~mv2.webp", "https://static.wixstatic.com/media/f6ccd1_752e126ead3b483b83092baff39628c4~mv2.png", "https://static.wixstatic.com/media/f6ccd1_f767869322af418e900f0ebf5a5e17c5~mv2.png", "https://static.wixstatic.com/media/f6ccd1_425d4e4cbdaa4840a88df040b3544e5a~mv2.png", "https://static.wixstatic.com/media/f6ccd1_70af60c3906f452ba14ab91569c1d865~mv2.png", "https://static.wixstatic.com/media/f6ccd1_296c0ac742c34dda93a0a482d81bba3c~mv2.webp", "https://static.wixstatic.com/media/f6ccd1_120acc2080694546959e9af3888c9623~mv2.png", "https://static.wixstatic.com/media/f6ccd1_f07e5e3d60a746d7954475ffe4a12610~mv2.png", "https://static.wixstatic.com/media/f6ccd1_32e9fd433aa74047947c9bc8fdbb1f30~mv2.png"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'tenant-hn-muebles',
    'ZGB-146-NM',
    'Grifo Monocomando Extensible de Acero Inoxidable Smak | Negro Mate',
    'Moderniza tu cocina con el Grifo Monocomando Extensible Smak, una combinación perfecta de diseño vanguardista y funcionalidad superior. Su elegante acabado en negro mate le otorga un toque contemporáneo a cualquier lavatrastos, mientras que su manguera extraíble y cuello alto facilitan la limpieza de ollas voluminosas y el lavado diario de tu vajilla con total comodidad.
Características Principales
 • Manguera Extensible Integrada: Permite dirigir el flujo de agua exactamente adonde lo necesitas, llegando a cada rincón del lavatrastos o llenando recipientes fuera de él.
 • 2 Modos de Salida de Agua: Cambia fácilmente entre modo chorro (salida continua e ideal para llenar ollas rápidamente) y modo spray (ducha suave óptima para enjuagar vajilla, frutas y verduras).
 • Rotación Completa de 360°: El cuello gira libremente en todas las direcciones, brindando máxima flexibilidad en lavatrastos de una o dos pozas.
 • Fabricación en Acero Inoxidable: Estructura robusta y duradera, resistente a la corrosión, el óxido y las manchas de agua para un acabado impecable por más tiempo.
 • Manejo Monocomando Práctico: Regula el caudal y la temperatura del agua de forma suave y precisa con una sola mano.
 • Fácil Instalación: Diseñado para montarse de manera rápida y sencilla en conexiones estándar de cocina.',
    1350.00,
    1090.00,
    10,
    '40 × 25.4 cm',
    'Latón macizo y manguera siliconada extraíble',
    'Negro Mate, Gris Inox',
    'Cocina y Baño',
    '["grifo monocomando", "llave lavatrastos", "grifo extensible", "negro mate", "gris inox", "inox", "acero inoxidable", "todd", "zgb-146-nm", "zgb-146-inox", "146"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_f837bab47cfe4210a6faec455b7a1db2~mv2.webp", "https://static.wixstatic.com/media/f6ccd1_752e126ead3b483b83092baff39628c4~mv2.png", "https://static.wixstatic.com/media/f6ccd1_f767869322af418e900f0ebf5a5e17c5~mv2.png", "https://static.wixstatic.com/media/f6ccd1_425d4e4cbdaa4840a88df040b3544e5a~mv2.png", "https://static.wixstatic.com/media/f6ccd1_70af60c3906f452ba14ab91569c1d865~mv2.png", "https://static.wixstatic.com/media/f6ccd1_296c0ac742c34dda93a0a482d81bba3c~mv2.webp", "https://static.wixstatic.com/media/f6ccd1_120acc2080694546959e9af3888c9623~mv2.png", "https://static.wixstatic.com/media/f6ccd1_f07e5e3d60a746d7954475ffe4a12610~mv2.png", "https://static.wixstatic.com/media/f6ccd1_32e9fd433aa74047947c9bc8fdbb1f30~mv2.png"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

-- 5. Silla de Ruedas Plegable Smak - Estructura Resistente y Confort (ZGF-503)
INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'smak',
    'ZGF-503',
    'Silla de Ruedas Plegable Smak - Estructura Resistente y Confort',
    'Brinda movilidad, seguridad y autonomía a tus seres queridos con la silla de ruedas Smak. Diseñada para ofrecer un desplazamiento suave y confortable, es la solución ideal para el uso diario en el hogar o para traslados en Honduras.
Características Principales
 • Doble Sistema de Control: Ruedas traseras grandes con aros para autopropulsión del usuario y manubrios con frenos de mano para mayor seguridad del asistente.
 • Diseño Ergonómico y Confortable: Asiento y respaldo acolchados en tela sintética de alta resistencia, suave al tacto y muy fácil de limpiar.
 • Apoyabrazos y Reposapiés: Apoyabrazos con superficie acolchada y reposapiés individuales para una postura óptima y un ascenso o descenso más cómodo.
 • Bolsillo Posterior: Práctico compartimento en la parte trasera del respaldo para guardar documentos, medicamentos u objetos personales durante los trayectos.',
    3200.00,
    2790.00,
    10,
    '88 × 99 × 67 cm',
    '120 kg (Estructura de acero cromado y lona impermeable)',
    'Negro',
    'Salud y Cuidado',
    '["silla de ruedas", "ruedas", "plegable", "salud", "ortopedica", "zgf-503", "503"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_25b1c5d058b548d0aa0a256ded90d9b9~mv2.png", "https://static.wixstatic.com/media/f6ccd1_5355bae28a104175bd1e1b56dbafff0a~mv2.png", "https://static.wixstatic.com/media/f6ccd1_dae9c24ef5e74b9687f83b184d52ac32~mv2.png", "https://static.wixstatic.com/media/f6ccd1_76ae7baa52e64039af2487800bc533a3~mv2.png", "https://static.wixstatic.com/media/f6ccd1_485395bbbe86465db7ae2b18cc9eb02e~mv2.png"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'tenant-hn-muebles',
    'ZGF-503',
    'Silla de Ruedas Plegable Smak - Estructura Resistente y Confort',
    'Brinda movilidad, seguridad y autonomía a tus seres queridos con la silla de ruedas Smak. Diseñada para ofrecer un desplazamiento suave y confortable, es la solución ideal para el uso diario en el hogar o para traslados en Honduras.
Características Principales
 • Doble Sistema de Control: Ruedas traseras grandes con aros para autopropulsión del usuario y manubrios con frenos de mano para mayor seguridad del asistente.
 • Diseño Ergonómico y Confortable: Asiento y respaldo acolchados en tela sintética de alta resistencia, suave al tacto y muy fácil de limpiar.
 • Apoyabrazos y Reposapiés: Apoyabrazos con superficie acolchada y reposapiés individuales para una postura óptima y un ascenso o descenso más cómodo.
 • Bolsillo Posterior: Práctico compartimento en la parte trasera del respaldo para guardar documentos, medicamentos u objetos personales durante los trayectos.',
    3200.00,
    2790.00,
    10,
    '88 × 99 × 67 cm',
    '120 kg (Estructura de acero cromado y lona impermeable)',
    'Negro',
    'Salud y Cuidado',
    '["silla de ruedas", "ruedas", "plegable", "salud", "ortopedica", "zgf-503", "503"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_25b1c5d058b548d0aa0a256ded90d9b9~mv2.png", "https://static.wixstatic.com/media/f6ccd1_5355bae28a104175bd1e1b56dbafff0a~mv2.png", "https://static.wixstatic.com/media/f6ccd1_dae9c24ef5e74b9687f83b184d52ac32~mv2.png", "https://static.wixstatic.com/media/f6ccd1_76ae7baa52e64039af2487800bc533a3~mv2.png", "https://static.wixstatic.com/media/f6ccd1_485395bbbe86465db7ae2b18cc9eb02e~mv2.png"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

-- 6. Diablo Carro de Carga Plegable de Aluminio Smak | Capacidad 90 kg (ZGS-622)
INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'smak',
    'ZGS-622',
    'Diablo Carro de Carga Plegable de Aluminio Smak | Capacidad 90 kg',
    'Facilita el transporte de cajas, mercadería y cargas pesadas sin lastimar tu espalda con el Diablo Carro de Carga Plegable de Aluminio Smak. Diseñado para brindar la máxima resistencia con el menor peso posible, es el aliado ideal para negocios, bodegas, servicios de entrega, mudanzas o para las tareas pesadas del hogar en Honduras.
Su sistema plegable de un solo toque y su mango telescópico te permiten ajustarlo a tu medida y guardarlo fácilmente en la paila, el baúl del carro o detrás de una puerta sin ocupar espacio.
Características Principales
 • Estructura de Aluminio Liviana y Resistente: Fabricado en aluminio de alta durabilidad que soporta trabajo pesado manteniendo una estructura ágil y fácil de maniobrar.
 • Altura Regulable: Cuenta con un mango telescópico que se ajusta desde 70 cm (altura mínima) hasta 110 cm (altura máxima) para adaptarse cómodamente a la estatura del usuario y a diferentes tipos de carga.
 • Ruedas de Goma Maciza: Garantizan un rodamiento suave y silencioso sobre diversos tipos de piso (concreto, adoquín, azulejo), libres de mantenimiento y totalmente a prueba de pinchazos.
 • Gran Capacidad de Carga (90 kg): Diseñado para soportar con total estabilidad hasta 90 kilos (aprox. 198 lbs) distribuida en su pala reforzada.
 • Pala Amplia y Plegable: Base metálica de 25 x 35 cm que ofrece un excelente punto de apoyo para cajas grandes, garrafones, sacos y electrodomésticos.
 • Diseño Ultra Compacto: Tanto la base como las ruedas se pliegan hacia adentro para guardarse en espacios reducidos o llevarlo contigo a cualquier lugar de trabajo.',
    1200.00,
    990.00,
    10,
    '30 × 24 × 71/107 cm',
    '90 kg (200 lbs)',
    'Negro',
    'Muebles y Organización',
    '["carro de carga", "diablo", "plegable", "carretilla", "aluminio", "90 kg", "zgs-622", "622"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_86523fe262b54b66b5559ad4a8ed516e~mv2.png", "https://static.wixstatic.com/media/f6ccd1_7e1b0e4e37d14e08b94f0e0cf8b1a522~mv2.png", "https://static.wixstatic.com/media/f6ccd1_6eb34532285c4dd2b4a2535857ca1c1b~mv2.png"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'tenant-hn-muebles',
    'ZGS-622',
    'Diablo Carro de Carga Plegable de Aluminio Smak | Capacidad 90 kg',
    'Facilita el transporte de cajas, mercadería y cargas pesadas sin lastimar tu espalda con el Diablo Carro de Carga Plegable de Aluminio Smak. Diseñado para brindar la máxima resistencia con el menor peso posible, es el aliado ideal para negocios, bodegas, servicios de entrega, mudanzas o para las tareas pesadas del hogar en Honduras.
Su sistema plegable de un solo toque y su mango telescópico te permiten ajustarlo a tu medida y guardarlo fácilmente en la paila, el baúl del carro o detrás de una puerta sin ocupar espacio.
Características Principales
 • Estructura de Aluminio Liviana y Resistente: Fabricado en aluminio de alta durabilidad que soporta trabajo pesado manteniendo una estructura ágil y fácil de maniobrar.
 • Altura Regulable: Cuenta con un mango telescópico que se ajusta desde 70 cm (altura mínima) hasta 110 cm (altura máxima) para adaptarse cómodamente a la estatura del usuario y a diferentes tipos de carga.
 • Ruedas de Goma Maciza: Garantizan un rodamiento suave y silencioso sobre diversos tipos de piso (concreto, adoquín, azulejo), libres de mantenimiento y totalmente a prueba de pinchazos.
 • Gran Capacidad de Carga (90 kg): Diseñado para soportar con total estabilidad hasta 90 kilos (aprox. 198 lbs) distribuida en su pala reforzada.
 • Pala Amplia y Plegable: Base metálica de 25 x 35 cm que ofrece un excelente punto de apoyo para cajas grandes, garrafones, sacos y electrodomésticos.
 • Diseño Ultra Compacto: Tanto la base como las ruedas se pliegan hacia adentro para guardarse en espacios reducidos o llevarlo contigo a cualquier lugar de trabajo.',
    1200.00,
    990.00,
    10,
    '30 × 24 × 71/107 cm',
    '90 kg (200 lbs)',
    'Negro',
    'Muebles y Organización',
    '["carro de carga", "diablo", "plegable", "carretilla", "aluminio", "90 kg", "zgs-622", "622"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_86523fe262b54b66b5559ad4a8ed516e~mv2.png", "https://static.wixstatic.com/media/f6ccd1_7e1b0e4e37d14e08b94f0e0cf8b1a522~mv2.png", "https://static.wixstatic.com/media/f6ccd1_6eb34532285c4dd2b4a2535857ca1c1b~mv2.png"]'::jsonb,
    TRUE
) ON CONFLICT (tenant_id, sku) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    regular_price = EXCLUDED.regular_price,
    sale_price = EXCLUDED.sale_price,
    stock = EXCLUDED.stock,
    dimensions = EXCLUDED.dimensions,
    weight_limit = EXCLUDED.weight_limit,
    colors = EXCLUDED.colors,
    category = EXCLUDED.category,
    keywords = EXCLUDED.keywords,
    images = EXCLUDED.images,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;
