# ADR-008: Seguridad Multi-Tenant, Hardening JWT y Consola Super Admin SaaS

- **Estado:** Aceptado e Implementado
- **Fecha:** 2026-12-15
- **Autor:** Arquitecto de Software Principal & Senior Lead Engineer (SyborX / SDOP Framework)
- **Contexto:** Evolución de SMAKBOT a Plataforma SaaS Multi-Tenant Comercial (`ROLE_SUPER_ADMIN` y `ROLE_TENANT_ADMIN`)

---

## 1. Contexto y Planteamiento del Problema

Al escalar SMAKBOT de un despliegue orientado a un solo comercio hacia una **plataforma SaaS multi-tenant** para múltiples clientes simultáneos, la auditoría de seguridad y arquitectura identificó 6 brechas críticas:

1. **Vulnerabilidad de Aislamiento Multi-Tenant (IDOR por Header `X-Tenant-ID`):**
   - Los controladores administrativos (`AdminCatalogController`, `AdminOrderController`, `AdminKnowledgeController`) aceptaban el header HTTP `X-Tenant-ID` sin contrastarlo contra el `tenantId` ni el `role` firmados dentro del token JWT. Un `ROLE_TENANT_ADMIN` malicioso podía alterar el header y leer/modificar/eliminar recursos de otro cliente.
2. **Credenciales Hardcodeadas (Backdoor de Respaldo):**
   - `AuthController.java`, `auth.service.ts` y `login.component.ts` contenían credenciales en texto plano (`admin` / `123qwe...` y `SMAK-Admin` / `Admin123`) como fallback o botones de autocompletado rápido, anulando cualquier cambio de contraseña o baja en PostgreSQL (`app_users`).
3. **Secreto JWT Hardcodeado sin Validación por Perfil:**
   - `JwtTokenProvider` utilizaba una clave fija embebida en el código fuente sin exigir la variable de entorno `JWT_SECRET` en producción.
4. **Falta de Protección Anti Fuerza Bruta y Endurecimiento de Endpoints:**
   - `/api/v1/auth/login` carecía de *rate limiting*.
   - La subida de archivos (`POST /api/v1/images/**`) y todos los endpoints de `/actuator/**` estaban abiertos al público.
5. **Ausencia de Consola Super Admin SaaS:**
   - No existía API ni interfaz Angular para dar de alta/suspender comercios (`tenants`), gestionar usuarios en BD (`app_users`), configurar canales WhatsApp Meta por tenant ni visualizar métricas globales consolidadas.
6. **Suspensión de Tenants sin Corte Efectivo:**
   - Desactivar un tenant en BD no detenía el procesamiento conversacional en `SalesEngineService` ni bloqueaba el acceso al panel de sus administradores.

---

## 2. Decisiones de Arquitectura

### 2.1. Aislamiento Estricto Multi-Tenant vía `TenantSecurityContext`
Se introduce [TenantSecurityContext.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/main/java/com/smakbot/core/infrastructure/config/security/TenantSecurityContext.java) como punto único de resolución de tenant autorizado:
- **`ROLE_TENANT_ADMIN`:** Se **ignora** el header `X-Tenant-ID` entrante y se fuerza siempre `principal.tenantId()` extraído del JWT verificado. Toda mutación sobre un recurso existente (producto, regla, campaña, orden) ejecuta `assertResourceBelongsToTenant(...)` lanzando `AccessDeniedException` (HTTP `403`) ante discrepancias.
- **`ROLE_SUPER_ADMIN`:** Puede operar sobre cualquier tenant indicado en `X-Tenant-ID` y acceder de forma exclusiva a `/api/v1/admin/super/**` (`@PreAuthorize("hasRole('SUPER_ADMIN')")`).

### 2.2. Autenticación 100% Persistida en PostgreSQL + BCrypt + Rate Limiting
- Se eliminan todos los *fallbacks* de credenciales hardcodeadas en `AuthController.java`, `auth.service.ts` y `login.component.ts`.
- Se incorpora [LoginRateLimitService.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/main/java/com/smakbot/core/infrastructure/service/redis/LoginRateLimitService.java) respaldado por Redis (con fallback en memoria): bloquea por 15 minutos (`HTTP 429`) tras 5 intentos fallidos por combinación `IP + username`.
- Se añade `POST /api/v1/auth/change-password` para rotación autogestionada de contraseña y revocación real del JWT en Redis desde el `logout()` del frontend Angular.
- En el login de un `ROLE_TENANT_ADMIN` y en `SalesEngineService.process(...)`, se verifica `tenant.active == true`; suspender un comercio detiene inmediatamente tanto su panel como su chatbot.

### 2.3. Hardening JWT con Cookie HttpOnly (Zero `localStorage` / `sessionStorage`)
- `AuthController` emite el JWT dentro de una cookie `HttpOnly; SameSite=Lax` (`SMAKBOT_SESSION`, con flag `Secure` automático sobre HTTPS) y la expira en `/logout` (`Max-Age=0`) junto con su revocación en Redis.
- `JwtAuthenticationFilter` lee el JWT desde `Authorization: Bearer` (clientes API/Swagger) o desde la cookie `HttpOnly` `SMAKBOT_SESSION` (SPA Angular).
- El frontend Angular mantiene el perfil autenticado únicamente en RAM (`BehaviorSubject` hidratado vía `GET /api/v1/auth/me`) y **no escribe ningún dato en `localStorage` ni `sessionStorage`**, eliminando `ChatLocalStorageAdapter` del bundle de producción.
- La migración `V19__superadmin_production_user.sql` elimina la cuenta seed `admin` y establece el Super Admin propietario único con correo electrónico y hash BCrypt en `app_users`.
- `JwtTokenProvider` lee `smakbot.jwt.secret` (`JWT_SECRET`) y `smakbot.jwt.expiration-ms` (`JWT_EXPIRATION_MS`, default 8 horas), incluye claim `jti` (UUID único) y **falla en arranque** (`IllegalStateException`) si el perfil activo es `prod` y no se provee un secreto de al menos 256 bits (32 bytes).
- En `SecurityConfig`:
  - `POST /api/v1/images/**` requiere autenticación JWT; solo `GET /api/v1/images/file/**` permanece público.
  - Solo `/actuator/health` es público; el resto de `/actuator/**` requiere `ROLE_SUPER_ADMIN`.
  - `/api/v1/admin/super/**` exige `ROLE_SUPER_ADMIN`.
  - Se activan cabeceras `X-Content-Type-Options: nosniff` y `X-Frame-Options: DENY`.
  - CORS separa políticas: `*` únicamente para `/api/v1/chat/**` (widget embebible) y `ADMIN_ORIGINS` con `allowCredentials = true` para el panel administrativo.

### 2.4. Consola Super Admin SaaS Fullstack (`/api/v1/admin/super/**`)
- Se crea [SuperAdminController.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/main/java/com/smakbot/core/infrastructure/adapter/in/web/SuperAdminController.java) y su contraparte Angular (`SuperAdminService` + secciones `super-metrics`, `super-tenants`, `super-users` en `AdminDashboardComponent`):
  - **Métricas Globales:** Tenants activos/suspendidos, usuarios, productos, sesiones de chat, pedidos, canales WhatsApp e ingresos confirmados por comercio.
  - **CRUD de Tenants:** Alta con onboarding opcional del primer `ROLE_TENANT_ADMIN`, edición de giro/persona/políticas, suspensión inmediata y configuración de WhatsApp Cloud API (con enmascaramiento de tokens en lectura).
  - **CRUD de Usuarios (`app_users`):** Creación con hash BCrypt, edición de rol/tenant, reseteo de contraseña, activación/desactivación y borrado (con protección contra auto-bloqueo o auto-eliminación del Super Admin).

---

## 3. Consecuencias y Compromisos

### Positivas
- **Aislamiento Real Entre Clientes:** Elimina por diseño la fuga o modificación cruzada de datos entre comercios (OWASP A01 Broken Access Control).
- **Operación SaaS Autónoma:** El propietario de la plataforma puede dar de alta nuevos clientes, asignar administradores, conectar su WhatsApp Meta y monitorear KPIs sin tocar SQL ni código.
- **Seguridad Lista para Producción:** Sin secretos ni contraseñas en el bundle Angular ni backdoors en el backend, con protección anti fuerza bruta y revocación de sesiones en Redis.

### Consideraciones Futuras
- En despliegues con múltiples instancias de frontend/dominio propio, se recomienda migrar el almacenamiento del JWT en el navegador de `localStorage` a cookies `HttpOnly; Secure; SameSite=Strict` con Refresh Tokens de corta duración.
- Evaluar cifrado AES-GCM en reposo para `whatsapp_configs.access_token` mediante una llave KMS/env dedicada (`WHATSAPP_ENC_KEY`).
