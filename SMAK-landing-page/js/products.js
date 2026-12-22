/**
 * ====================================================================
 * SMAK HONDURAS - CATÁLOGO DE PRODUCTOS & CONFIGURACIÓN
 * ====================================================================
 * 
 * Este archivo centraliza la configuración general y el catálogo de
 * productos de SMAK Honduras.
 * ====================================================================
 */

const SMAK_CONFIG = {
  "storeName": "SMAK Honduras",
  "slogan": "Creamos los espacios donde vives, trabajas y disfrutas",
  "whatsappNumber": "50498008559",
  "whatsappDisplay": "+504 9800-8559",
  "email": "smakhonduras@gmail.com",
  "schedule": "Lunes a Viernes: 9:00 am - 7:00 pm",
  "shippingNotice": "Envío gratis a toda Honduras vía Cargo Expreso",
  "address": "Plaza Krisale, Puerto Cortés, Honduras",
  "instagramUrl": "https://www.instagram.com/",
  "facebookUrl": "https://www.facebook.com/",
  "generalMessage": "¡Hola SMAK Honduras! Deseo consultar el catálogo y disponibilidad de productos."
};

const SMAK_CATEGORIES = [
  {
    "id": "all",
    "name": "Todos los Productos",
    "icon": "grid"
  },
  {
    "id": "Sillas y Bancos",
    "name": "Sillas y Bancos",
    "displayName": "SILLAS",
    "subtitle": "Línea Tolix, Ejecutivas y Bancos",
    "image": "https://static.wixstatic.com/media/f6ccd1_585455612c3744408a737c745f312c3c~mv2.jpeg/v1/fit/w_500,h_500,q_90/file.jpg"
  },
  {
    "id": "Muebles y Organización",
    "name": "Muebles y Organización",
    "displayName": "MUEBLES",
    "subtitle": "Mesas Mármol, Escritorios y Percheros",
    "image": "https://static.wixstatic.com/media/f6ccd1_2c34eb84c77e430dbc3e36343249ddcd~mv2.webp/v1/fit/w_500,h_500,q_90/file.webp"
  },
  {
    "id": "Cocina y Baño",
    "name": "Cocina y Baño",
    "displayName": "COCINA Y BAÑO",
    "subtitle": "Columnas de Ducha en Acero Inoxidable",
    "image": "https://static.wixstatic.com/media/f6ccd1_cede824b013d41a0bfcbd7b870bf6211~mv2.png/v1/fit/w_500,h_500,q_90/file.png"
  },
  {
    "id": "Escaleras",
    "name": "Escaleras",
    "displayName": "ESCALERAS",
    "subtitle": "Aluminio Multipropósito de Alta Resistencia",
    "image": "https://static.wixstatic.com/media/f6ccd1_298a5327119e41eca093ab5b636ff305~mv2.png/v1/fit/w_500,h_500,q_90/file.png"
  },
  {
    "id": "Salud y Cuidado",
    "name": "Salud y Cuidado",
    "displayName": "SALUD Y MOVILIDAD",
    "subtitle": "Sillas de Ruedas Plegables y Confort",
    "image": "https://static.wixstatic.com/media/f6ccd1_25b1c5d058b548d0aa0a256ded90d9b9~mv2.png/v1/fit/w_500,h_500,q_90/file.png"
  }
];

const SMAK_PRODUCTS = [
  {
    "id": "prod-1",
    "sku": "SKM-955-CA-NE",
    "name": "Silla Gamer Rom CA Negro/Negro",
    "category": "Sillas y Bancos",
    "badge": "MÁS VENDIDO",
    "price": 3190,
    "regularPrice": 3600,
    "inStock": true,
    "stock": 232,
    "image": "https://images.unsplash.com/photo-1598550476439-6847785fcea6?auto=format&fit=crop&w=800&q=80",
    "gallery": [
      "https://images.unsplash.com/photo-1598550476439-6847785fcea6?auto=format&fit=crop&w=800&q=80"
    ],
    "description": "Silla Gamer Rom CA Negro/Negro (SKU: SKM-955-CA-NE). Acabado en Rosa con Blanco y Negra. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 130 × 52 cm",
      "Capacidad / soporte: 160 kg (Estructura de acero tubular reforzado)",
      "Color / acabado: Rosa con Blanco y Negra",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "130 × 52 cm",
    "weightLimit": "160 kg (Estructura de acero tubular reforzado)",
    "colors": "Rosa con Blanco y Negra"
  },
  {
    "id": "prod-2",
    "sku": "SKM-959-CA-NE",
    "name": "Silla con Apoya Pies Miles Premium Smak",
    "category": "Sillas y Bancos",
    "badge": "MÁS VENDIDO",
    "price": 3390,
    "regularPrice": 3800,
    "inStock": true,
    "stock": 10,
    "image": "https://static.wixstatic.com/media/f6ccd1_ab6cf8e2ba824f42bb241f8376366097~mv2.jpeg",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_ab6cf8e2ba824f42bb241f8376366097~mv2.jpeg",
      "https://static.wixstatic.com/media/f6ccd1_c7e644f2d03540308fc0f9f80a710a5c~mv2.jpeg",
      "https://static.wixstatic.com/media/f6ccd1_859d5295da6c41bc924b6c717b92df8d~mv2.jpeg",
      "https://static.wixstatic.com/media/f6ccd1_36dceca5ba4b432fa7c579170315e59e~mv2.jpeg"
    ],
    "description": "Disfruta del máximo confort en tu oficina, estudio o espacio de trabajo con la Silla con Apoya Pies Miles Premium de la marca Smak. Este producto se encuentra disponible en múltiples colores para que puedas elegir el que mejor se adapte a tu estilo y decoración.",
    "features": [
      "Altura regulable mediante gas: Permite ajustar la altura del asiento de manera cómoda y precisa.",
      "Confort superior: Cuenta con un asiento de espuma confortable y un elegante tapizado de ecocuero.",
      "Apoya pies integrado: Ofrece un soporte adicional para descansar las piernas durante tus momentos de pausa o lectura.",
      "Inclinación deseada: Permite reclinar el respaldo para adaptarse a tus necesidades de descanso o concentración."
    ],
    "dimensions": "110 × 55 cm",
    "weightLimit": "160 kg (Pistón clase 4 y base de acero cromado)",
    "colors": "Negro, Café"
  },
  {
    "id": "prod-3",
    "sku": "SKM-959-CA-MA",
    "name": "Silla con Apoya Pies Miles Premium Smak - Café",
    "category": "Sillas y Bancos",
    "badge": "OFERTA",
    "price": 3390,
    "regularPrice": 3800,
    "inStock": true,
    "stock": 10,
    "image": "https://static.wixstatic.com/media/f6ccd1_9bbd6f3d04784a12a15188c02c4b78ed~mv2.png",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_9bbd6f3d04784a12a15188c02c4b78ed~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_d3624821ed9c43ca9e309957cbe80c02~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_2c5eb12f38b642c887f2f4ba4d86e019~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_3cc4353424e74c1b8ab843be821a3621~mv2.png"
    ],
    "description": "Disfruta del máximo confort en tu oficina, estudio o espacio de trabajo con la Silla con Apoya Pies Miles Premium de la marca Smak. Este producto se encuentra disponible en múltiples colores para que puedas elegir el que mejor se adapte a tu estilo y decoración.",
    "features": [
      "Altura regulable mediante gas: Permite ajustar la altura del asiento de manera cómoda y precisa.",
      "Confort superior: Cuenta con un asiento de espuma confortable y un elegante tapizado de ecocuero.",
      "Apoya pies integrado: Ofrece un soporte adicional para descansar las piernas durante tus momentos de pausa o lectura.",
      "Inclinación deseada: Permite reclinar el respaldo para adaptarse a tus necesidades de descanso o concentración."
    ],
    "dimensions": "110 × 55 cm",
    "weightLimit": "160 kg (Pistón clase 4 y base de acero cromado)",
    "colors": "Café"
  },
  {
    "id": "prod-4",
    "sku": "SKM-956-CA-NE",
    "name": "Silla Ergonómica Ejecutiva Wynn con Apoya Pies Smak",
    "category": "Sillas y Bancos",
    "badge": "OFERTA",
    "price": 2950,
    "regularPrice": 3400,
    "inStock": true,
    "stock": 10,
    "image": "https://static.wixstatic.com/media/f6ccd1_e976bd6d652542d28e2fe66832b37b9b~mv2.png",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_e976bd6d652542d28e2fe66832b37b9b~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_e943065f17b944b29536d3c553106d7d~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_ca3bd7f469334d8fa458797bcdecc96c~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_732b7144906f43eba6a96408f6d86528~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_3eb6c36619604914aa134b3544bc52dd~mv2.png"
    ],
    "description": "Disfruta del máximo confort y rendimiento en tu espacio de trabajo o zona de juego con la Silla Gamer Ejecutiva Wynn con Apoya Pies de la marca Smak Office. Este modelo se encuentra disponible en múltiples colores para combinar a la perfección con tu estilo y decoración.",
    "features": [
      "Altura regulable mediante gas: Permite ajustar la altura de la silla de forma sencilla y segura.",
      "Malla transpirable y asiento de espuma confortable: Materiales diseñados para ofrecer frescura y comodidad prolongada.",
      "Apoyo lumbar: Diseñado ergonómicamente para cuidar tu postura durante largas horas.",
      "Inclinación deseada: Permite reclinar el respaldo según el nivel de descanso o concentración que necesites.",
      "Apoya brazos y cabeza: Brinda un soporte completo para relajar los brazos, el cuello y la cabeza.",
      "Apoya pies integrado: Ofrece un extra de comodidad para tus momentos de descanso."
    ],
    "dimensions": "120 × 52 cm",
    "weightLimit": "140 kg (Malla de nylon de alta tenacidad)",
    "colors": "Negro, Gris"
  },
  {
    "id": "prod-5",
    "sku": "SKM-956-CA-GR",
    "name": "Silla Ergonómica Ejecutiva Wynn con Apoya Pies Smak - Gris",
    "category": "Sillas y Bancos",
    "badge": "OFERTA",
    "price": 2950,
    "regularPrice": 3400,
    "inStock": true,
    "stock": 10,
    "image": "https://static.wixstatic.com/media/f6ccd1_636ed51dee0044d7b4bda6507f7879cf~mv2.png",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_636ed51dee0044d7b4bda6507f7879cf~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_28d1a0d8851f4aae849e4cd0c817dec2~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_9ee793a9a4884febbc7fe78f42a37fa9~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_c57d07c511274e7d9392b4147ba74891~mv2.png"
    ],
    "description": "Disfruta del máximo confort y rendimiento en tu espacio de trabajo o zona de juego con la Silla Gamer Ejecutiva Wynn con Apoya Pies de la marca Smak Office. Este modelo se encuentra disponible en múltiples colores para combinar a la perfección con tu estilo y decoración.",
    "features": [
      "Altura regulable mediante gas: Permite ajustar la altura de la silla de forma sencilla y segura.",
      "Malla transpirable y asiento de espuma confortable: Materiales diseñados para ofrecer frescura y comodidad prolongada.",
      "Apoyo lumbar: Diseñado ergonómicamente para cuidar tu postura durante largas horas.",
      "Inclinación deseada: Permite reclinar el respaldo según el nivel de descanso o concentración que necesites.",
      "Apoya brazos y cabeza: Brinda un soporte completo para relajar los brazos, el cuello y la cabeza.",
      "Apoya pies integrado: Ofrece un extra de comodidad para tus momentos de descanso."
    ],
    "dimensions": "120 × 52 cm",
    "weightLimit": "140 kg (Malla de nylon de alta tenacidad)",
    "colors": "Gris"
  },
  {
    "id": "prod-6",
    "sku": "SKM-935-NE",
    "name": "Silla de Despacho Ezri Negra",
    "category": "Sillas y Bancos",
    "badge": "MÁS VENDIDO",
    "price": 1790,
    "regularPrice": 2100,
    "inStock": true,
    "stock": 133,
    "image": "https://images.unsplash.com/photo-1581539250439-c96689b516dd?auto=format&fit=crop&w=800&q=80",
    "gallery": [
      "https://images.unsplash.com/photo-1581539250439-c96689b516dd?auto=format&fit=crop&w=800&q=80"
    ],
    "description": "Silla de Despacho Ezri Negra (SKU: SKM-935-NE). Acabado en Negro. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 47 × 92 cm",
      "Capacidad / soporte: 120 kg (Uso de oficina y escritorio)",
      "Color / acabado: Negro",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "47 × 92 cm",
    "weightLimit": "120 kg (Uso de oficina y escritorio)",
    "colors": "Negro"
  },
  {
    "id": "prod-7",
    "sku": "SKM-953-NE-MP",
    "name": "Taburete Tolix Negro con Respaldo y Asiento de Madera",
    "category": "Sillas y Bancos",
    "badge": "MÁS VENDIDO",
    "price": 1250,
    "regularPrice": 1450,
    "inStock": true,
    "stock": 296,
    "image": "https://static.wixstatic.com/media/f6ccd1_585455612c3744408a737c745f312c3c~mv2.jpeg/v1/fit/w_500,h_500,q_90/file.jpg",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_585455612c3744408a737c745f312c3c~mv2.jpeg/v1/fit/w_500,h_500,q_90/file.jpg"
    ],
    "description": "Taburete Tolix Negro con Respaldo y Asiento de Madera (SKU: SKM-953-NE-MP). Acabado en Negro. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 45 × 45 × 100 cm",
      "Capacidad / soporte: 150 kg (Madera maciza y acero al carbono)",
      "Color / acabado: Negro",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "45 × 45 × 100 cm",
    "weightLimit": "150 kg (Madera maciza y acero al carbono)",
    "colors": "Negro"
  },
  {
    "id": "prod-8",
    "sku": "SKM-952-NE-MP",
    "name": "Taburete Alto Tolix Negro Pino (Sin Respaldo)",
    "category": "Sillas y Bancos",
    "badge": "MÁS VENDIDO",
    "price": 950,
    "regularPrice": 1100,
    "inStock": true,
    "stock": 173,
    "image": "https://static.wixstatic.com/media/f6ccd1_05e3e3f9d650496295eb83f88062824f~mv2.jpeg/v1/fit/w_500,h_500,q_90/file.jpg",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_05e3e3f9d650496295eb83f88062824f~mv2.jpeg/v1/fit/w_500,h_500,q_90/file.jpg"
    ],
    "description": "Taburete Alto Tolix Negro Pino (Sin Respaldo) (SKU: SKM-952-NE-MP). Acabado en Negro. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 45 × 45 × 76 cm",
      "Capacidad / soporte: 150 kg (Estructura de acero prensado con cruz inferior)",
      "Color / acabado: Negro",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "45 × 45 × 76 cm",
    "weightLimit": "150 kg (Estructura de acero prensado con cruz inferior)",
    "colors": "Negro"
  },
  {
    "id": "prod-9",
    "sku": "SKM-951-NE",
    "name": "Taburete Tolix Negro Simple (Metálico)",
    "category": "Sillas y Bancos",
    "badge": "OFERTA",
    "price": 850,
    "regularPrice": 990,
    "inStock": true,
    "stock": 29,
    "image": "https://static.wixstatic.com/media/f6ccd1_0fe037c544c64b67b703a05bbd9b93ce~mv2.png/v1/fit/w_500,h_500,q_90/file.png",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_0fe037c544c64b67b703a05bbd9b93ce~mv2.png/v1/fit/w_500,h_500,q_90/file.png"
    ],
    "description": "Taburete Tolix Negro Simple (Metálico) (SKU: SKM-951-NE). Acabado en Negro. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 39 × 76 cm",
      "Capacidad / soporte: 150 kg (100% acero estampado)",
      "Color / acabado: Negro",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "39 × 76 cm",
    "weightLimit": "150 kg (100% acero estampado)",
    "colors": "Negro"
  },
  {
    "id": "prod-10",
    "sku": "SKM-972-NE",
    "name": "Taburete Tolix Negro con Respaldo",
    "category": "Sillas y Bancos",
    "badge": "OFERTA",
    "price": 1090,
    "regularPrice": 1300,
    "inStock": true,
    "stock": 20,
    "image": "https://static.wixstatic.com/media/f6ccd1_9b3b6d535e2f44ce874c930c6439971a~mv2.png/v1/fit/w_500,h_500,q_90/file.png",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_9b3b6d535e2f44ce874c930c6439971a~mv2.png/v1/fit/w_500,h_500,q_90/file.png"
    ],
    "description": "Taburete Tolix Negro con Respaldo (SKU: SKM-972-NE). Acabado en Negro y Gris. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 45 × 45 × 100 cm",
      "Capacidad / soporte: 150 kg por banco (Acero prensado)",
      "Color / acabado: Negro y Gris",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "45 × 45 × 100 cm",
    "weightLimit": "150 kg por banco (Acero prensado)",
    "colors": "Negro y Gris"
  },
  {
    "id": "prod-11",
    "sku": "SKM-972-GR",
    "name": "Taburete Tolix Gris con Respaldo",
    "category": "Sillas y Bancos",
    "badge": "OFERTA",
    "price": 1090,
    "regularPrice": 1300,
    "inStock": true,
    "stock": 2,
    "image": "https://static.wixstatic.com/media/f6ccd1_9b3b6d535e2f44ce874c930c6439971a~mv2.png/v1/fit/w_500,h_500,q_90/file.png",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_9b3b6d535e2f44ce874c930c6439971a~mv2.png/v1/fit/w_500,h_500,q_90/file.png"
    ],
    "description": "Taburete Tolix Gris con Respaldo (SKU: SKM-972-GR). Acabado en Negro y Gris. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 45 × 45 × 100 cm",
      "Capacidad / soporte: 150 kg por banco (Acero prensado)",
      "Color / acabado: Negro y Gris",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "45 × 45 × 100 cm",
    "weightLimit": "150 kg por banco (Acero prensado)",
    "colors": "Negro y Gris"
  },
  {
    "id": "prod-12",
    "sku": "ZGS-926-NE",
    "name": "Taburete Elam Negro",
    "category": "Sillas y Bancos",
    "badge": "OFERTA",
    "price": 1190,
    "regularPrice": 1400,
    "inStock": true,
    "stock": 11,
    "image": "https://static.wixstatic.com/media/f6ccd1_53b24274ff094c6c8351fee0e5a97ca3~mv2.webp/v1/fit/w_500,h_500,q_90/file.webp",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_53b24274ff094c6c8351fee0e5a97ca3~mv2.webp/v1/fit/w_500,h_500,q_90/file.webp"
    ],
    "description": "Taburete Elam Negro (SKU: ZGS-926-NE). Acabado en Negro. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 32 × 47/61 cm",
      "Capacidad / soporte: 120 kg (Pistón a gas reforzado)",
      "Color / acabado: Negro",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "32 × 47/61 cm",
    "weightLimit": "120 kg (Pistón a gas reforzado)",
    "colors": "Negro"
  },
  {
    "id": "prod-13",
    "sku": "ZGS-101-NE",
    "name": "Taburete Kira Negro con Respaldo",
    "category": "Sillas y Bancos",
    "badge": "OFERTA",
    "price": 1290,
    "regularPrice": 1500,
    "inStock": true,
    "stock": 21,
    "image": "https://static.wixstatic.com/media/f6ccd1_17b38c26f362413ea77815f7efe4ff39~mv2.png/v1/fit/w_500,h_500,q_90/file.png",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_17b38c26f362413ea77815f7efe4ff39~mv2.png/v1/fit/w_500,h_500,q_90/file.png"
    ],
    "description": "Taburete Kira Negro con Respaldo (SKU: ZGS-101-NE). Acabado en Negro. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 38 × 40 × 63/83 cm",
      "Capacidad / soporte: 130 kg (Pistón hidráulico de uso pesado)",
      "Color / acabado: Negro",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "38 × 40 × 63/83 cm",
    "weightLimit": "130 kg (Pistón hidráulico de uso pesado)",
    "colors": "Negro"
  },
  {
    "id": "prod-14",
    "sku": "ZGS-946-120x30x180",
    "name": "Estantería de Metal y Madera 120×30×180cm",
    "category": "Muebles y Organización",
    "badge": "OFERTA",
    "price": 2850,
    "regularPrice": 3200,
    "inStock": true,
    "stock": 49,
    "image": "https://images.unsplash.com/photo-1594620302200-9a762244a156?auto=format&fit=crop&w=900&q=85",
    "gallery": [
      "https://images.unsplash.com/photo-1594620302200-9a762244a156?auto=format&fit=crop&w=900&q=85"
    ],
    "description": "Estantería de Metal y Madera 120×30×180cm (SKU: ZGS-946-120x30x180). Acabado en Metálico con madera. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 120 × 30 × 180 cm",
      "Capacidad / soporte: 80 kg por nivel (Uso comercial y residencial)",
      "Color / acabado: Metálico con madera",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "120 × 30 × 180 cm",
    "weightLimit": "80 kg por nivel (Uso comercial y residencial)",
    "colors": "Metálico con madera"
  },
  {
    "id": "prod-15",
    "sku": "ZGS-944-120x80x75",
    "name": "Mesa de Comedor de Madera y Hierro 120×80×75cm",
    "category": "Muebles y Organización",
    "badge": "OFERTA",
    "price": 2990,
    "regularPrice": 3400,
    "inStock": true,
    "stock": 35,
    "image": "https://images.unsplash.com/photo-1615066390971-03e4e1c36ddf?auto=format&fit=crop&w=800&q=80",
    "gallery": [
      "https://images.unsplash.com/photo-1615066390971-03e4e1c36ddf?auto=format&fit=crop&w=800&q=80"
    ],
    "description": "Mesa de Comedor de Madera y Hierro 120×80×75cm (SKU: ZGS-944-120x80x75). Acabado en Negro. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 120 × 80 × 75 cm",
      "Capacidad / soporte: 150 kg (Madera maciza y hierro estructural)",
      "Color / acabado: Negro",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "120 × 80 × 75 cm",
    "weightLimit": "150 kg (Madera maciza y hierro estructural)",
    "colors": "Negro"
  },
  {
    "id": "prod-16",
    "sku": "ZGS-943-120x60x75",
    "name": "Escritorio de Madera y Hierro 120×60×75cm",
    "category": "Muebles y Organización",
    "badge": "OFERTA",
    "price": 2250,
    "regularPrice": 2600,
    "inStock": true,
    "stock": 68,
    "image": "https://images.unsplash.com/photo-1518455027359-f3f8164ba6bd?auto=format&fit=crop&w=800&q=80",
    "gallery": [
      "https://images.unsplash.com/photo-1518455027359-f3f8164ba6bd?auto=format&fit=crop&w=800&q=80"
    ],
    "description": "Escritorio de Madera y Hierro 120×60×75cm (SKU: ZGS-943-120x60x75). Acabado en Negro. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 120 × 60 × 75 cm",
      "Capacidad / soporte: 120 kg (Estructura de acero al carbono y madera)",
      "Color / acabado: Negro",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "120 × 60 × 75 cm",
    "weightLimit": "120 kg (Estructura de acero al carbono y madera)",
    "colors": "Negro"
  },
  {
    "id": "prod-17",
    "sku": "ZGM-032-NENE",
    "name": "Set de Mesas de Centro Nido Smak - Acabado Símil Mármol",
    "category": "Muebles y Organización",
    "badge": "OFERTA",
    "price": 2450,
    "regularPrice": 2800,
    "inStock": true,
    "stock": 10,
    "image": "https://static.wixstatic.com/media/f6ccd1_64b93d3a16c1468cba141776aada33c3~mv2.png",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_64b93d3a16c1468cba141776aada33c3~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_e91d7101f4414098b49c59675019961d~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_e4bb54b9d4694581a13c3d5e45804711~mv2.jpg",
      "https://static.wixstatic.com/media/f6ccd1_9953fdd6ec7647dfa1c87a690ef4aedd~mv2.jpg",
      "https://static.wixstatic.com/media/f6ccd1_04d776c508744476b5681289a0b1ac40~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_c527d216e44247e7b75941a6e4a4b8c2~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_21980b49d9d143e6a73b72e1157afe97~mv2.jpg"
    ],
    "description": "Renueva tu sala con este elegante y versátil set de dos mesas de la marca Smak. Su diseño moderno y funcionalidad te permiten adaptarlas a cualquier espacio, brindándote una superficie cómoda y estilizada para tu hogar en Honduras.",
    "features": [
      "Diseño tipo nido: El set incluye dos mesas redondas de diferentes proporciones que permiten colocar la más pequeña parcialmente debajo de la más grande.",
      "Superficie elegante: Ambas mesas cuentan con una superficie clara adornada con vetas, simulando un sofisticado acabado en mármol.",
      "Estructura resistente: El soporte está fabricado con una base de metal tubular en un contrastante color negro.",
      "Base abierta: La estructura metálica tiene un diseño semi-circular abierto en la parte inferior, lo que hace posible su acomodo en conjunto.",
      "Estilo versátil: Por su estética contemporánea, son ideales para colocarse frente a un sofá en el área de la sala de estar."
    ],
    "dimensions": "70×45 cm y 50×38 cm",
    "weightLimit": "50 kg por mesa (Acero y cubierta símil mármol)",
    "colors": "Blanco, Negro"
  },
  {
    "id": "prod-18",
    "sku": "ZGM-017-NE",
    "name": "Sofá Silla Reclinable 1 Cuerpo Giratorio 360° Nobby Negra",
    "category": "Sillas y Bancos",
    "badge": "OFERTA",
    "price": 3890,
    "regularPrice": 4500,
    "inStock": true,
    "stock": 4,
    "image": "https://images.unsplash.com/photo-1586023492125-27b2c045efd7?auto=format&fit=crop&w=800&q=80",
    "gallery": [
      "https://images.unsplash.com/photo-1586023492125-27b2c045efd7?auto=format&fit=crop&w=800&q=80"
    ],
    "description": "Sofá Silla Reclinable 1 Cuerpo Giratorio 360° Nobby Negra (SKU: ZGM-017-NE). Acabado en Negro. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 57 × 60 × 87 cm",
      "Capacidad / soporte: 160 kg (Estructura interna de acero y reclinable)",
      "Color / acabado: Negro",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "57 × 60 × 87 cm",
    "weightLimit": "160 kg (Estructura interna de acero y reclinable)",
    "colors": "Negro"
  },
  {
    "id": "prod-19",
    "sku": "ZGF-503",
    "name": "Silla de Ruedas Plegable Smak - Estructura Resistente y Confort",
    "category": "Salud y Cuidado",
    "badge": "OFERTA",
    "price": 2790,
    "regularPrice": 3200,
    "inStock": true,
    "stock": 10,
    "image": "https://static.wixstatic.com/media/f6ccd1_25b1c5d058b548d0aa0a256ded90d9b9~mv2.png",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_25b1c5d058b548d0aa0a256ded90d9b9~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_5355bae28a104175bd1e1b56dbafff0a~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_dae9c24ef5e74b9687f83b184d52ac32~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_76ae7baa52e64039af2487800bc533a3~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_485395bbbe86465db7ae2b18cc9eb02e~mv2.png"
    ],
    "description": "Brinda movilidad, seguridad y autonomía a tus seres queridos con la silla de ruedas Smak. Diseñada para ofrecer un desplazamiento suave y confortable, es la solución ideal para el uso diario en el hogar o para traslados en Honduras.",
    "features": [
      "Doble Sistema de Control: Ruedas traseras grandes con aros para autopropulsión del usuario y manubrios con frenos de mano para mayor seguridad del asistente.",
      "Diseño Ergonómico y Confortable: Asiento y respaldo acolchados en tela sintética de alta resistencia, suave al tacto y muy fácil de limpiar.",
      "Apoyabrazos y Reposapiés: Apoyabrazos con superficie acolchada y reposapiés individuales para una postura óptima y un ascenso o descenso más cómodo.",
      "Bolsillo Posterior: Práctico compartimento en la parte trasera del respaldo para guardar documentos, medicamentos u objetos personales durante los trayectos."
    ],
    "dimensions": "88 × 99 × 67 cm",
    "weightLimit": "120 kg (Estructura de acero cromado y lona impermeable)",
    "colors": "Negro"
  },
  {
    "id": "prod-20",
    "sku": "ZGB-210-NE",
    "name": "Hamaca Jardín con Techo y Almohadas Negro",
    "category": "Muebles y Organización",
    "badge": "OFERTA",
    "price": 3650,
    "regularPrice": 4200,
    "inStock": true,
    "stock": 6,
    "image": "https://images.unsplash.com/photo-1587588354456-ae376af71a25?auto=format&fit=crop&w=800&q=80",
    "gallery": [
      "https://images.unsplash.com/photo-1587588354456-ae376af71a25?auto=format&fit=crop&w=800&q=80"
    ],
    "description": "Hamaca Jardín con Techo y Almohadas Negro (SKU: ZGB-210-NE). Acabado en Negro. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 59 × 61 × 46 cm",
      "Capacidad / soporte: 200 kg (Para 2-3 personas)",
      "Color / acabado: Negro",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "59 × 61 × 46 cm",
    "weightLimit": "200 kg (Para 2-3 personas)",
    "colors": "Negro"
  },
  {
    "id": "prod-21",
    "sku": "ZGB-148-NM",
    "name": "Pileta de Cocina Multifuncional Negro Mate Savadir",
    "category": "Cocina y Baño",
    "badge": "OFERTA",
    "price": 3990,
    "regularPrice": 4600,
    "inStock": true,
    "stock": 52,
    "image": "https://images.unsplash.com/photo-1584622650111-993a426fbf0a?auto=format&fit=crop&w=800&q=80",
    "gallery": [
      "https://images.unsplash.com/photo-1584622650111-993a426fbf0a?auto=format&fit=crop&w=800&q=80"
    ],
    "description": "Pileta de Cocina Multifuncional Negro Mate Savadir (SKU: ZGB-148-NM). Acabado en Negro. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 75 × 45 cm",
      "Capacidad / soporte: Acero inoxidable 304 nano-recubierto anti-grasa",
      "Color / acabado: Negro",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "75 × 45 cm",
    "weightLimit": "Acero inoxidable 304 nano-recubierto anti-grasa",
    "colors": "Negro"
  },
  {
    "id": "prod-22",
    "sku": "ZGB-146-NM",
    "name": "Grifo Monocomando Extensible de Acero Inoxidable Smak | Negro Mate",
    "category": "Cocina y Baño",
    "badge": "OFERTA",
    "price": 1090,
    "regularPrice": 1350,
    "inStock": true,
    "stock": 10,
    "image": "https://static.wixstatic.com/media/f6ccd1_f837bab47cfe4210a6faec455b7a1db2~mv2.webp",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_f837bab47cfe4210a6faec455b7a1db2~mv2.webp",
      "https://static.wixstatic.com/media/f6ccd1_752e126ead3b483b83092baff39628c4~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_f767869322af418e900f0ebf5a5e17c5~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_425d4e4cbdaa4840a88df040b3544e5a~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_70af60c3906f452ba14ab91569c1d865~mv2.png"
    ],
    "description": "Moderniza tu cocina con el Grifo Monocomando Extensible Smak, una combinación perfecta de diseño vanguardista y funcionalidad superior. Su elegante acabado en negro mate le otorga un toque contemporáneo a cualquier lavatrastos, mientras que su manguera extraíble y cuello alto facilitan la limpieza de ollas voluminosas y el lavado diario de tu vajilla con total comodidad.",
    "features": [
      "Manguera Extensible Integrada: Permite dirigir el flujo de agua exactamente adonde lo necesitas, llegando a cada rincón del lavatrastos o llenando recipientes fuera de él.",
      "2 Modos de Salida de Agua: Cambia fácilmente entre modo chorro (salida continua e ideal para llenar ollas rápidamente) y modo spray (ducha suave óptima para enjuagar vajilla, frutas y verduras).",
      "Rotación Completa de 360°: El cuello gira libremente en todas las direcciones, brindando máxima flexibilidad en lavatrastos de una o dos pozas.",
      "Fabricación en Acero Inoxidable: Estructura robusta y duradera, resistente a la corrosión, el óxido y las manchas de agua para un acabado impecable por más tiempo.",
      "Manejo Monocomando Práctico: Regula el caudal y la temperatura del agua de forma suave y precisa con una sola mano.",
      "Fácil Instalación: Diseñado para montarse de manera rápida y sencilla en conexiones estándar de cocina."
    ],
    "dimensions": "40 × 25.4 cm",
    "weightLimit": "Latón macizo y manguera siliconada extraíble",
    "colors": "Negro Mate, Gris Inox"
  },
  {
    "id": "prod-23",
    "sku": "ZGB-146-INOX",
    "name": "Grifo Monocomando Extensible de Acero Inoxidable Smak | Gris Inox",
    "category": "Cocina y Baño",
    "badge": "OFERTA",
    "price": 1090,
    "regularPrice": 1350,
    "inStock": true,
    "stock": 10,
    "image": "https://static.wixstatic.com/media/f6ccd1_296c0ac742c34dda93a0a482d81bba3c~mv2.webp",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_296c0ac742c34dda93a0a482d81bba3c~mv2.webp",
      "https://static.wixstatic.com/media/f6ccd1_120acc2080694546959e9af3888c9623~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_f07e5e3d60a746d7954475ffe4a12610~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_32e9fd433aa74047947c9bc8fdbb1f30~mv2.png"
    ],
    "description": "Moderniza tu cocina con el Grifo Monocomando Extensible Smak, una combinación perfecta de diseño vanguardista y funcionalidad superior. Su elegante acabado en acero inoxidable le otorga un toque contemporáneo a cualquier lavatrastos, mientras que su manguera extraíble y cuello alto facilitan la limpieza de ollas voluminosas y el lavado diario de tu vajilla con total comodidad.",
    "features": [
      "Manguera Extensible Integrada: Permite dirigir el flujo de agua exactamente adonde lo necesitas, llegando a cada rincón del lavatrastos o llenando recipientes fuera de él.",
      "2 Modos de Salida de Agua: Cambia fácilmente entre modo chorro (salida continua e ideal para llenar ollas rápidamente) y modo spray (ducha suave óptima para enjuagar vajilla, frutas y verduras).",
      "Rotación Completa de 360°: El cuello gira libremente en todas las direcciones, brindando máxima flexibilidad en lavatrastos de una o dos pozas.",
      "Fabricación en Acero Inoxidable: Estructura robusta y duradera, resistente a la corrosión, el óxido y las manchas de agua para un acabado impecable por más tiempo.",
      "Manejo Monocomando Práctico: Regula el caudal y la temperatura del agua de forma suave y precisa con una sola mano.",
      "Fácil Instalación: Diseñado para montarse de manera rápida y sencilla en conexiones estándar de cocina."
    ],
    "dimensions": "40 × 25.4 cm",
    "weightLimit": "Acero inoxidable SUS 304 cepillado",
    "colors": "Gris Inox"
  },
  {
    "id": "prod-24",
    "sku": "ZGS-707",
    "name": "Escalera Tipo Andamio Multipropósito 16 Escalones + Plancha",
    "category": "Escaleras",
    "badge": "OFERTA",
    "price": 3350,
    "regularPrice": 3800,
    "inStock": true,
    "stock": 12,
    "image": "https://static.wixstatic.com/media/f6ccd1_298a5327119e41eca093ab5b636ff305~mv2.png/v1/fit/w_500,h_500,q_90/file.png",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_298a5327119e41eca093ab5b636ff305~mv2.png/v1/fit/w_500,h_500,q_90/file.png"
    ],
    "description": "Escalera Tipo Andamio Multipropósito 16 Escalones + Plancha (SKU: ZGS-707). Acabado en Metálico. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 34 × 120/440 cm",
      "Capacidad / soporte: 150 kg (Aluminio de aviación 6063)",
      "Color / acabado: Metálico",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "34 × 120/440 cm",
    "weightLimit": "150 kg (Aluminio de aviación 6063)",
    "colors": "Metálico"
  },
  {
    "id": "prod-25",
    "sku": "ZGS-622",
    "name": "Diablo Carro de Carga Plegable de Aluminio Smak | Capacidad 90 kg",
    "category": "Muebles y Organización",
    "badge": "OFERTA",
    "price": 990,
    "regularPrice": 1200,
    "inStock": true,
    "stock": 10,
    "image": "https://static.wixstatic.com/media/f6ccd1_86523fe262b54b66b5559ad4a8ed516e~mv2.png",
    "gallery": [
      "https://static.wixstatic.com/media/f6ccd1_86523fe262b54b66b5559ad4a8ed516e~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_7e1b0e4e37d14e08b94f0e0cf8b1a522~mv2.png",
      "https://static.wixstatic.com/media/f6ccd1_6eb34532285c4dd2b4a2535857ca1c1b~mv2.png"
    ],
    "description": "Facilita el transporte de cajas, mercadería y cargas pesadas sin lastimar tu espalda con el Diablo Carro de Carga Plegable de Aluminio Smak. Diseñado para brindar la máxima resistencia con el menor peso posible, es el aliado ideal para negocios, bodegas, servicios de entrega, mudanzas o para las tareas pesadas del hogar en Honduras. Su sistema plegable de un solo toque y su mango telescópico te permiten ajustarlo a tu medida y guardarlo fácilmente en la paila, el baúl del carro o detrás de una puerta sin ocupar espacio.",
    "features": [
      "Estructura de Aluminio Liviana y Resistente: Fabricado en aluminio de alta durabilidad que soporta trabajo pesado manteniendo una estructura ágil y fácil de maniobrar.",
      "Altura Regulable: Cuenta con un mango telescópico que se ajusta desde 70 cm (altura mínima) hasta 110 cm (altura máxima) para adaptarse cómodamente a la estatura del usuario y a diferentes tipos de carga.",
      "Ruedas de Goma Maciza: Garantizan un rodamiento suave y silencioso sobre diversos tipos de piso (concreto, adoquín, azulejo), libres de mantenimiento y totalmente a prueba de pinchazos.",
      "Gran Capacidad de Carga (90 kg): Diseñado para soportar con total estabilidad hasta 90 kilos (aprox. 198 lbs) distribuida en su pala reforzada.",
      "Pala Amplia y Plegable: Base metálica de 25 x 35 cm que ofrece un excelente punto de apoyo para cajas grandes, garrafones, sacos y electrodomésticos.",
      "Diseño Ultra Compacto: Tanto la base como las ruedas se pliegan hacia adentro para guardarse en espacios reducidos o llevarlo contigo a cualquier lugar de trabajo."
    ],
    "dimensions": "30 × 24 × 71/107 cm",
    "weightLimit": "90 kg (200 lbs)",
    "colors": "Negro"
  },
  {
    "id": "prod-26",
    "sku": "ZGS-534-RS",
    "name": "Bicicleta Infantil Rosa Rin 14",
    "category": "Salud y Cuidado",
    "badge": "OFERTA",
    "price": 1890,
    "regularPrice": 2200,
    "inStock": true,
    "stock": 2,
    "image": "https://images.unsplash.com/photo-1511994298241-608e28f14fde?auto=format&fit=crop&w=800&q=80",
    "gallery": [
      "https://images.unsplash.com/photo-1511994298241-608e28f14fde?auto=format&fit=crop&w=800&q=80"
    ],
    "description": "Bicicleta Infantil Rosa Rin 14 (SKU: ZGS-534-RS). Acabado en Rosa. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 102 × 70/78 cm",
      "Capacidad / soporte: 35 kg (Estructura de acero reforzado)",
      "Color / acabado: Rosa",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "102 × 70/78 cm",
    "weightLimit": "35 kg (Estructura de acero reforzado)",
    "colors": "Rosa"
  },
  {
    "id": "prod-27",
    "sku": "SKM-955-CA-NE-BL",
    "name": "Silla Gamer Rom CA Negro/Blanco",
    "category": "Sillas y Bancos",
    "badge": "AGOTADO",
    "price": 3190,
    "regularPrice": 3600,
    "inStock": false,
    "stock": 0,
    "image": "https://images.unsplash.com/photo-1616627547584-bf28cee262db?auto=format&fit=crop&w=800&q=80",
    "gallery": [
      "https://images.unsplash.com/photo-1616627547584-bf28cee262db?auto=format&fit=crop&w=800&q=80"
    ],
    "description": "Silla Gamer Rom CA Negro/Blanco (SKU: SKM-955-CA-NE-BL). Acabado en Negro con Blanco. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 130 × 52 cm",
      "Capacidad / soporte: 160 kg",
      "Color / acabado: Negro con Blanco",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "130 × 52 cm",
    "weightLimit": "160 kg",
    "colors": "Negro con Blanco"
  },
  {
    "id": "prod-28",
    "sku": "SKM-955-CA-NE-RO",
    "name": "Silla Gamer Rom CA Negro/Rojo",
    "category": "Sillas y Bancos",
    "badge": "AGOTADO",
    "price": 3190,
    "regularPrice": 3600,
    "inStock": false,
    "stock": 0,
    "image": "https://images.unsplash.com/photo-1592899677977-9c10ca588bbd?auto=format&fit=crop&w=800&q=80",
    "gallery": [
      "https://images.unsplash.com/photo-1592899677977-9c10ca588bbd?auto=format&fit=crop&w=800&q=80"
    ],
    "description": "Silla Gamer Rom CA Negro/Rojo (SKU: SKM-955-CA-NE-RO). Acabado en Negro con Rojo. Ideal para entrega inmediata con Cargo Expreso.",
    "features": [
      "Medidas oficiales: 130 × 52 cm",
      "Capacidad / soporte: 160 kg",
      "Color / acabado: Negro con Rojo",
      "100% nuevo de fábrica con garantía contra defectos de fabricación"
    ],
    "dimensions": "130 × 52 cm",
    "weightLimit": "160 kg",
    "colors": "Negro con Rojo"
  }
];

// Helper para obtener dimensiones seguras
function getProductDimensions(p) {
  if (!p) return "Dimensiones estándar";
  return p.dimensions || "Dimensiones estándar según ficha técnica";
}

// Exportación para navegadores y entornos CommonJS (Node.js)
if (typeof window !== "undefined") {
  window.SMAK_CONFIG = SMAK_CONFIG;
  window.SMAK_CATEGORIES = SMAK_CATEGORIES;
  window.SMAK_PRODUCTS = SMAK_PRODUCTS;
  window.getProductDimensions = getProductDimensions;
}
if (typeof module !== "undefined" && module.exports) {
  module.exports = { SMAK_CONFIG, SMAK_CATEGORIES, SMAK_PRODUCTS, getProductDimensions };
}
