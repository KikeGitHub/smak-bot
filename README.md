# SMAKBOT · Plataforma SaaS Multi-Tenant de Comercio Conversacional (SDOP Framework)

Ecosistema comercial omnicanal y **SaaS Multi-Tenant** con integración a **WhatsApp Business Cloud API (Meta)**, **OpenAI (GPT + Vision + Whisper STT)**, **Frontend Angular 20**, **Backend Spring Boot 3 (Java 17)**, **PostgreSQL 17 (Flyway)** y **Redis 7**.

> 📖 **[Ver Guía Maestra de Validación y Operación (Paso a Paso)](./GUIA_VALIDACION_Y_OPERACION.md)**

---

## 🏗️ Arquitectura General y Módulos

```text
smakbot-demo/
├── backend/                     # Spring Boot 3 + Java 17 (Arquitectura Hexagonal)
│   ├── src/main/java/com/smakbot/core/
│   │   ├── domain/              # Entidades puras y Puertos (in/out)
│   │   ├── application/         # SalesEngineService, CatalogService, OrderService, Policies, GoogleMapsUrlResolver
│   │   └── infrastructure/
│   │       ├── adapter/in/web/  # AuthController, SuperAdminController, Admin*, WebChatController, WhatsAppWebhookController
│   │       ├── adapter/out/     # OpenAI, Meta Graph API, Cloudinary, Whisper, JPA/Redis
│   │       ├── config/security/ # SecurityConfig, JwtTokenProvider, JwtAuthenticationFilter, TenantSecurityContext
│   │       └── service/redis/   # JwtBlacklistService, LoginRateLimitService, WhatsAppIdempotencyService
│   └── src/main/resources/db/migration/  # Migraciones Flyway V1 .. V18
├── frontend/                    # Angular 20 Standalone SPA (Chat Widget + Panel Admin + Consola Super Admin)
│   ├── src/app/
│   │   ├── components/          # chat-widget, login, admin-dashboard (incluye consola Super Admin)
│   │   ├── services/            # auth.service.ts, super-admin.service.ts, speech.service.ts, transcription.service.ts
│   │   ├── interceptors/        # jwt.interceptor.ts (Bearer + auto-logout 401)
│   │   └── guards/              # auth.guard.ts
│   └── nginx.conf               # Reverse Proxy hacia backend:8080 + SPA routing
├── docs/
│   ├── adr/                     # Architecture Decision Records (ADR-001 .. ADR-008)
│   └── sdd/                     # Software Design Documents por módulo
├── docker-compose.yml           # Stack productivo (PostgreSQL 17, Redis 7, Backend, Frontend Nginx)
└── README.md
```

---

## 👥 Modelo SaaS Multi-Tenant y Roles

### 1. `ROLE_SUPER_ADMIN` (Propietario de la Plataforma)
Acceso exclusivo a la **Consola Super Admin** (`/api/v1/admin/super/**`) y visibilidad sobre todos los comercios:
* **📊 Métricas Globales SaaS:** Tenants activos/suspendidos, usuarios, productos, sesiones de chat, pedidos, canales WhatsApp conectados e ingresos confirmados por comercio.
* **🏢 CRUD de Tenants (`tenants`):** Alta de nuevos comercios con onboarding opcional de su primer administrador, edición de giro/persona/políticas, suspensión inmediata (pausa el panel y el chatbot del cliente) y configuración de **WhatsApp Cloud API** por tenant (`whatsapp_configs`).
* **👥 CRUD de Usuarios (`app_users`):** Creación de cuentas (`ROLE_SUPER_ADMIN` / `ROLE_TENANT_ADMIN`) con hash **BCrypt**, edición de rol y tenant asignado, restablecimiento de contraseñas y activación/desactivación (con bloqueo de auto-eliminación).
* **📂 Acceso Multi-Workspace:** Cambio rápido entre comercios para auditar o administrar el catálogo, reglas, campañas y pedidos de cualquier cliente.

### 2. `ROLE_TENANT_ADMIN` (Administrador de Comercio Cliente)
Confinado estrictamente a su `tenant_id` firmado en el JWT mediante `TenantSecurityContext` (ignora cualquier intento de suplantación por header `X-Tenant-ID`):
* **📦 Catálogo de Productos y SKUs:** Alta, edición, stock, precios, palabras clave y galería de imágenes (Cloudinary / local).
* **💬 Preguntas, Reglas y Sinónimos:** Configuración de FAQs, restricciones y diccionario semántico propio.
* **🌐 Campañas de Redes Sociales:** Mapeo de enlaces de Facebook/Instagram/TikTok a SKUs y generador `wa.me`.
* **📋 Pedidos y Despacho:** Gestión de estatus, guías de rastreo (Cargo Expreso), cancelación con reposición de inventario y auditoría.
* **🧪 Probador en Vivo:** Simulador integrado para validar respuestas del bot.
* **🔑 Autogestión de Contraseña:** Rotación de contraseña propia (`POST /api/v1/auth/change-password`).

---

## 🛡️ Seguridad JWT y Buenas Prácticas Implementadas

* **Autenticación 100% en PostgreSQL (`app_users` + BCrypt):** Sin credenciales hardcodeadas ni backdoors en backend o frontend; migración `V19` establece la cuenta Super Admin única del propietario.
* **Sesión por Cookie `HttpOnly` JWT (Zero `localStorage` / `sessionStorage`):** El navegador recibe la cookie `SMAKBOT_SESSION` (`HttpOnly; SameSite=Lax`, `Secure` en HTTPS) inaccesible desde JavaScript; el SPA Angular mantiene cero claves en `localStorage` y `sessionStorage`.
* **Aislamiento Multi-Tenant Anti-IDOR (`TenantSecurityContext`):** Cada petición administrativa valida pertenencia de recurso y confina al `ROLE_TENANT_ADMIN` a su `tenantId` del token.
* **JWT Hardening (`JwtTokenProvider`):** Firma HS256 con claim `jti` único y secreto externalizado vía `JWT_SECRET` (obligatorio >= 32 bytes en perfil `prod`, con *fail-fast* en arranque).
* **Revocación de Sesiones en Redis (`JwtBlacklistService`):** `POST /api/v1/auth/logout` invalida inmediatamente el JWT hasta su expiración.
* **Protección Anti Fuerza Bruta (`LoginRateLimitService`):** Bloqueo automático (`HTTP 429`) tras 5 intentos fallidos en 15 minutos por IP + usuario (Redis con fallback local).
* **Endurecimiento HTTP (`SecurityConfig`):**
  * Subida de imágenes (`POST /api/v1/images/**`) protegida por JWT; lectura de archivos (`GET /api/v1/images/file/**`) pública.
  * Solo `/actuator/health` público; resto de Actuator restringido a `ROLE_SUPER_ADMIN`.
  * Cabeceras `X-Content-Type-Options: nosniff` y `X-Frame-Options: DENY`.
  * CORS diferenciado (`*` para el widget embebible `/api/v1/chat/**` y `ADMIN_ORIGINS` para el panel administrativo).

---

## 🚀 Despliegue e Inicio Rápido

### Variables de Entorno Clave (`.env` / `docker-compose.yml`)
```env
SPRING_PROFILE=prod
DB_NAME=smakbot_db
DB_USER=postgres
DB_PASSWORD=<password-seguro>
JWT_SECRET=<clave-aleatoria-minimo-32-caracteres>
JWT_EXPIRATION_MS=28800000
ADMIN_ORIGINS=https://tu-dominio-admin.com
OPENAI_API_KEY=sk-...
META_OUTBOUND_ENABLED=true
CLOUDINARY_URL=cloudinary://...
```

### Ejecución con Docker Compose
```bash
docker compose up -d --build
```
* **Panel Administrativo (Login / Admin):** `http://localhost:8090/login` -> `/admin`
* **Widget Chat Web:** `http://localhost:8090/chat`
* **Swagger / OpenAPI:** `http://localhost:8090/swagger-ui.html`
* **Healthcheck:** `http://localhost:8090/actuator/health`

### Desarrollo Local
```bash
# Backend Spring Boot (Puerto 8080)
mvn -f backend/pom.xml spring-boot:run

# Pruebas unitarias Backend
mvn -f backend/pom.xml test

# Frontend Angular (Puerto 4200)
npm --prefix frontend start
npm --prefix frontend run build
```

---

## 📚 Documentación Técnica (ADR y SDD por Módulo)

### Architecture Decision Records (ADRs)
* [ADR-001: Selección de Stack Tecnológico](./docs/adr/ADR-001-stack-selection.md)
* [ADR-002: Caché en Redis e Idempotencia de Webhooks](./docs/adr/ADR-002-redis-caching-idempotency.md)
* [ADR-003: Integración Meta WhatsApp System User](./docs/adr/ADR-003-meta-whatsapp-system-user.md)
* [ADR-004: Persona Conversacional Honduras](./docs/adr/ADR-004-conversational-persona-honduras.md)
* [ADR-005: Sanitización, Tono y Logística Honduras](./docs/adr/ADR-005-sanitization-tone-and-honduras-logistics.md)
* [ADR-006: Traslado a Especialista de Mayoreo y Facturación RTN](./docs/adr/ADR-006-wholesale-handover-and-invoice-suppression.md)
* [ADR-007: Ciclo de Vida de Fotos y Resolución Resiliente de Catálogo](./docs/adr/ADR-007-product-photo-lifecycle-and-resilient-catalog-matching.md)
* [ADR-008: Seguridad Multi-Tenant, Hardening JWT y Consola Super Admin SaaS](./docs/adr/ADR-008-multitenant-security-jwt-hardening-and-superadmin-saas.md)

### Software Design Documents (SDDs por Módulo)
* [SDD Core Platform (Arquitectura Hexagonal y DDL)](./docs/sdd/sdd-smakbot-core.md)
* [SDD Seguridad, Autenticación JWT y Multi-Tenancy](./docs/sdd/sdd-security-auth-jwt-multitenancy.md)
* [SDD Consola Super Admin SaaS (Tenants, Usuarios y Métricas)](./docs/sdd/sdd-superadmin-saas-console.md)
* [SDD Backend Motor Conversacional v2](./docs/sdd/sdd-backend-conversational-engine-v2.md)
* [SDD Frontend Chat Widget v2](./docs/sdd/sdd-frontend-chat-widget-v2.md)
* [SDD Redis y Rendimiento](./docs/sdd/sdd-redis-and-performance.md)
