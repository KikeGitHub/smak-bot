-- ============================================================================
-- V28: Alta de las 3 variantes de color solicitadas sin duplicados en 'smak':
--   - ART0004: Silla Ergonómica Ejecutiva Wynn con Apoya Pies Smak - Gris (4 fotos Gris)
--   - ART0006: Silla con Apoya Pies Miles Premium Smak - Café (4 fotos Café)
--   - ART0011: Grifo Monocomando Extensible de Acero Inoxidable Smak | Plateado (4 fotos Plateado/Inox)
-- Y separación limpia de fotos/color en ART0003 (Negro), ART0005 (Negro) y ART0010 (Negro Mate).
-- ============================================================================

-- 1. ART0004: Silla Ergonómica Ejecutiva Wynn con Apoya Pies Smak - Gris
INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'smak',
    'ART0004',
    'Silla Ergonómica Ejecutiva Wynn con Apoya Pies Smak - Gris',
    'Disfruta del máximo confort y rendimiento en tu espacio de trabajo o zona de juego con la Silla Gamer Ejecutiva Wynn con Apoya Pies de la marca Smak Office en color Gris.
Características Principales
 • Altura regulable mediante gas: Permite ajustar la altura de la silla de forma sencilla y segura.
 • Malla transpirable y asiento de espuma confortable: Materiales diseñados para ofrecer frescura y comodidad prolongada.
 • Apoyo lumbar: Diseñado ergonómicamente para cuidar tu postura durante largas horas.
 • Inclinación deseada: Permite reclinar el respaldo según el nivel de descanso o concentración que necesites.
 • Apoya brazos y cabeza: Brinda un soporte completo para relajar los brazos, el cuello y la cabeza.
 • Apoya pies integrado: Ofrece un extra de comodidad para tus momentos de descanso.',
    3400.00,
    1999.00,
    10,
    '120 × 52 cm',
    '140 kg (Malla de nylon de alta tenacidad)',
    'Gris',
    'Sillas y Bancos',
    '["silla ergonomica", "silla ergonomica gris", "wynn", "wynn gris", "apoyapies", "oficina", "malla", "gris", "art0004", "skm-956-ca-gr", "956"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_636ed51dee0044d7b4bda6507f7879cf~mv2.png", "https://static.wixstatic.com/media/f6ccd1_28d1a0d8851f4aae849e4cd0c817dec2~mv2.png", "https://static.wixstatic.com/media/f6ccd1_9ee793a9a4884febbc7fe78f42a37fa9~mv2.png", "https://static.wixstatic.com/media/f6ccd1_c57d07c511274e7d9392b4147ba74891~mv2.png"]'::jsonb,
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

-- 2. ART0006: Silla con Apoya Pies Miles Premium Smak - Café
INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'smak',
    'ART0006',
    'Silla con Apoya Pies Miles Premium Smak - Café',
    'Disfruta del máximo confort en tu oficina, estudio o espacio de trabajo con la Silla con Apoya Pies Miles Premium de la marca Smak en color Café.
Características Principales
 • Altura regulable mediante gas: Permite ajustar la altura del asiento de manera cómoda y precisa.
 • Confort superior: Cuenta con un asiento de espuma confortable y un elegante tapizado de ecocuero.
 • Apoya pies integrado: Ofrece un soporte adicional para descansar las piernas durante tus momentos de pausa o lectura.
 • Inclinación deseada: Permite reclinar el respaldo para adaptarse a tus necesidades de descanso o concentración.',
    3800.00,
    2399.00,
    10,
    '110 × 55 cm',
    '160 kg (Pistón clase 4 y base de acero cromado)',
    'Café',
    'Sillas y Bancos',
    '["silla ejecutiva", "sillon", "miles", "miles cafe", "miles marron", "apoyapies", "reclinable", "oficina", "cafe", "marron", "art0006", "skm-959-ca-ma", "959"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_9bbd6f3d04784a12a15188c02c4b78ed~mv2.png", "https://static.wixstatic.com/media/f6ccd1_d3624821ed9c43ca9e309957cbe80c02~mv2.png", "https://static.wixstatic.com/media/f6ccd1_2c5eb12f38b642c887f2f4ba4d86e019~mv2.png", "https://static.wixstatic.com/media/f6ccd1_3cc4353424e74c1b8ab843be821a3621~mv2.png"]'::jsonb,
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

-- 3. ART0011: Grifo Monocomando Extensible de Acero Inoxidable Smak | Plateado
INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock, dimensions, weight_limit, colors, category, keywords, images, is_active
) VALUES (
    'smak',
    'ART0011',
    'Grifo Monocomando Extensible de Acero Inoxidable Smak | Plateado',
    'Moderniza tu cocina con el Grifo Monocomando Extensible Smak en acabado Plateado (acero inoxidable cepillado), una combinación perfecta de diseño vanguardista y funcionalidad superior. Su manguera extraíble y cuello alto facilitan la limpieza de ollas voluminosas y el lavado diario de tu vajilla con total comodidad.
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
    'Acero inoxidable SUS 304 cepillado y manguera siliconada extraíble',
    'Plateado (Gris Inox)',
    'Cocina y Baño',
    '["grifo monocomando", "grifo plateado", "llave lavatrastos", "grifo extensible", "plateado", "gris inox", "inox", "acero inoxidable", "metalico", "todd", "art0011", "zgb-146-inox", "146"]'::jsonb,
    '["https://static.wixstatic.com/media/f6ccd1_296c0ac742c34dda93a0a482d81bba3c~mv2.webp", "https://static.wixstatic.com/media/f6ccd1_120acc2080694546959e9af3888c9623~mv2.png", "https://static.wixstatic.com/media/f6ccd1_f07e5e3d60a746d7954475ffe4a12610~mv2.png", "https://static.wixstatic.com/media/f6ccd1_32e9fd433aa74047947c9bc8fdbb1f30~mv2.png"]'::jsonb,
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

-- 4. Separar limpiamente las fotos y colores de sus pares oscuros en 'smak' (ART0003, ART0005, ART0010)
UPDATE products
SET colors = 'Negro',
    keywords = '["silla ergonomica", "silla ergonomica negra", "wynn", "wynn negra", "apoyapies", "oficina", "malla", "negro", "art0003", "skm-956-ca-ne", "956"]'::jsonb,
    images = '["https://static.wixstatic.com/media/f6ccd1_e976bd6d652542d28e2fe66832b37b9b~mv2.png", "https://static.wixstatic.com/media/f6ccd1_e943065f17b944b29536d3c553106d7d~mv2.png", "https://static.wixstatic.com/media/f6ccd1_ca3bd7f469334d8fa458797bcdecc96c~mv2.png", "https://static.wixstatic.com/media/f6ccd1_732b7144906f43eba6a96408f6d86528~mv2.png", "https://static.wixstatic.com/media/f6ccd1_3eb6c36619604914aa134b3544bc52dd~mv2.png"]'::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE tenant_id = 'smak' AND sku = 'ART0003';

UPDATE products
SET colors = 'Negro',
    keywords = '["silla ejecutiva", "sillon", "miles", "miles negra", "apoyapies", "reclinable", "oficina", "negro", "art0005", "skm-959-ca-ne", "959"]'::jsonb,
    images = '["https://static.wixstatic.com/media/f6ccd1_ab6cf8e2ba824f42bb241f8376366097~mv2.jpeg", "https://static.wixstatic.com/media/f6ccd1_c7e644f2d03540308fc0f9f80a710a5c~mv2.jpeg", "https://static.wixstatic.com/media/f6ccd1_859d5295da6c41bc924b6c717b92df8d~mv2.jpeg", "https://static.wixstatic.com/media/f6ccd1_36dceca5ba4b432fa7c579170315e59e~mv2.jpeg"]'::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE tenant_id = 'smak' AND sku = 'ART0005';

UPDATE products
SET colors = 'Negro Mate',
    keywords = '["grifo monocomando", "grifo negro", "llave lavatrastos", "grifo extensible", "negro mate", "todd", "art0010", "zgb-146-nm", "146"]'::jsonb,
    images = '["https://static.wixstatic.com/media/f6ccd1_f837bab47cfe4210a6faec455b7a1db2~mv2.webp", "https://static.wixstatic.com/media/f6ccd1_752e126ead3b483b83092baff39628c4~mv2.png", "https://static.wixstatic.com/media/f6ccd1_f767869322af418e900f0ebf5a5e17c5~mv2.png", "https://static.wixstatic.com/media/f6ccd1_425d4e4cbdaa4840a88df040b3544e5a~mv2.png", "https://static.wixstatic.com/media/f6ccd1_70af60c3906f452ba14ab91569c1d865~mv2.png"]'::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE tenant_id = 'smak' AND sku = 'ART0010';

-- 5. Garantizar cero duplicados heredados activos en 'smak'
UPDATE products
SET is_active = FALSE,
    updated_at = CURRENT_TIMESTAMP
WHERE tenant_id = 'smak'
  AND sku IN ('SKM-956-CA-NE', 'SKM-956-CA-GR', 'SKM-959-CA-NE', 'SKM-959-CA-MA', 'ZGB-146-NM', 'ZGB-146-INOX');
