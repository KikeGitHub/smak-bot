# Storefront Estático Multi-Tenant (Cloudflare Pages)

Plantilla web estática reutilizable (0 consumo de RAM en Hetzner) diseñada para desplegarse en **Cloudflare Pages** y conectarse a cualquier tenant de **SMAKBOT**.

## Despliegue en Cloudflare Pages
1. Crea un proyecto en Cloudflare Pages apuntando al directorio `storefront-template/`.
2. Sin paso de build requerido (HTML/CSS/JS puro).
3. Configura `window.STOREFRONT_CONFIG` (o pasa `?tenant=pasteleria-cdmx` en la URL para pruebas rápidas).

## Qué incluye
- Catálogo dinámico desde `GET /api/v1/public/tenants/{tenantId}/storefront`.
- Zonas de entrega y costos parametrizados por tenant.
- Aviso de privacidad parametrizado (LFPDPPP México).
- Widget de chat embebido conectado a `POST /api/v1/chat/message` con envío automático de atribución UTM (`utm_source`, `utm_medium`, `utm_campaign`, `fbclid`, `gclid`).
- Eventos GA4 (`page_view`, `view_item_list`, `view_item`, `search`, `click_whatsapp`, `chat_start`, `generate_lead`, `order_created`) y Meta Pixel (`PageView`, `ViewContent`, `Search`, `Contact`, `Lead`, `InitiateCheckout`) con consentimiento y sin disparar `Purchase` desde el cliente.
