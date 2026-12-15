# SDD: Módulo de Seguridad, Autenticación JWT y Aislamiento Multi-Tenant

- **Documento:** `/docs/sdd/sdd-security-auth-jwt-multitenancy.md`
- **Módulo:** `smakbot-core :: security & auth` + `frontend :: auth`
- **ADR Relacionado:** [ADR-008](../adr/ADR-008-multitenant-security-jwt-hardening-and-superadmin-saas.md)
- **Fecha:** 2026-12-15
- **Estado:** IMPLEMENTADO Y VERIFICADO

---

## 1. Propósito del Módulo

Garantizar la autenticación persistida en base de datos, autorización basada en roles (RBAC), protección anti fuerza bruta, revocación de tokens en Redis y aislamiento estricto de datos por comercio (`tenant_id`) en toda la plataforma SaaS SMAKBOT.

---

## 2. Arquitectura de Seguridad y Flujo de Petición

```mermaid
flowchart LR
    Client["Angular SPA / API Client"] -->|Bearer JWT + X-Tenant-ID| Filter["JwtAuthenticationFilter"]
    Filter -->|Valida firma HS256 & exp| Provider["JwtTokenProvider"]
    Filter -->|Consulta revocación| RedisBL["JwtBlacklistService (Redis)"]
    Filter -->|Puebla Principal| SecCtx["SecurityContextHolder"]
    SecCtx --> SecCfg["SecurityConfig (RBAC / URL Rules)"]
    SecCfg --> Ctrl["Admin / SuperAdmin Controllers"]
    Ctrl -->|Resuelve tenant efectivo| TenantCtx["TenantSecurityContext"]
    TenantCtx -->|ROLE_TENANT_ADMIN: fuerza JWT.tenantId| Service["Domain / Application Services"]
    TenantCtx -->|ROLE_SUPER_ADMIN: permite X-Tenant-ID| Service
```

---

## 3. Componentes Backend

### 3.1. `AuthController` (`/api/v1/auth`)
Archivo: [AuthController.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/main/java/com/smakbot/core/infrastructure/adapter/in/web/AuthController.java)

| Endpoint | Método | Acceso | Descripción |
| :--- | :--- | :--- | :--- |
| `/api/v1/auth/login` | `POST` | Público | Valida credenciales contra PostgreSQL (`app_users`) con BCrypt, verifica rate limit (`LoginRateLimitService`), valida estado activo del usuario y del tenant, y emite JWT. |
| `/api/v1/auth/me` | `GET` | Autenticado | Retorna `username`, `role`, `tenantId`, `fullName` del JWT vigente. |
| `/api/v1/auth/change-password` | `POST` | Autenticado | Valida contraseña actual con BCrypt, exige mínimo 8 caracteres y persiste nuevo hash en `app_users`. |
| `/api/v1/auth/logout` | `POST` | Autenticado | Agrega el JWT actual a `JwtBlacklistService` (Redis TTL = tiempo restante del token) y limpia el `SecurityContext`. |

### 3.2. `JwtTokenProvider` y `JwtAuthenticationFilter`
Archivos:
- [JwtTokenProvider.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/main/java/com/smakbot/core/infrastructure/config/security/JwtTokenProvider.java)
- [JwtAuthenticationFilter.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/main/java/com/smakbot/core/infrastructure/config/security/JwtAuthenticationFilter.java)

* **Claims emitidos:** `jti` (UUID), `sub` (`username`), `role` (`ROLE_SUPER_ADMIN` | `ROLE_TENANT_ADMIN`), `tenantId`, `fullName`, `iat`, `exp`.
* **Validación de entorno:**
  * `smakbot.jwt.secret` (`JWT_SECRET`): obligatorio (>= 32 bytes / 256 bits) en perfil `prod`. En `dev` emite advertencia y usa llave temporal de desarrollo.
  * `smakbot.jwt.expiration-ms` (`JWT_EXPIRATION_MS`): 8 horas (`28800000` ms) por defecto.

### 3.3. `LoginRateLimitService`
Archivo: [LoginRateLimitService.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/main/java/com/smakbot/core/infrastructure/service/redis/LoginRateLimitService.java)

* **Clave Redis:** `smakbot:auth:rl:{clientIp}:{username}`
* **Política por defecto:** Máximo `5` intentos fallidos (`LOGIN_MAX_ATTEMPTS`) en ventana de `15` minutos (`LOGIN_WINDOW_MINUTES`). Al exceder el límite responde `429 Too Many Requests`.
* **Resiliencia:** Fallback automático a `ConcurrentHashMap` en memoria si Redis no está disponible.

### 3.4. `TenantSecurityContext` (Prevención Anti-IDOR)
Archivo: [TenantSecurityContext.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/main/java/com/smakbot/core/infrastructure/config/security/TenantSecurityContext.java)

* `resolveAuthorizedTenantId(requestedTenantId)`:
  * Si el usuario es `ROLE_TENANT_ADMIN`, **descarta** `X-Tenant-ID` y devuelve estrictamente `principal.tenantId()`.
  * Si el usuario es `ROLE_SUPER_ADMIN`, respeta `X-Tenant-ID`.
* `assertResourceBelongsToTenant(resourceTenantId, authorizedTenantId)`: valida pertenencia en `PUT`, `PATCH` y `DELETE` de productos (`CatalogService`), reglas (`AdminKnowledgeController`), campañas (`AdminKnowledgeController`) y pedidos (`OrderService`). Si no coincide, lanza `AccessDeniedException` -> `HTTP 403 Forbidden` vía `GlobalExceptionHandler`.

### 3.5. Matriz de Autorización (`SecurityConfig`)
Archivo: [SecurityConfig.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/main/java/com/smakbot/core/infrastructure/config/security/SecurityConfig.java)

| Ruta / Patrón | Regla de Acceso | Política CORS |
| :--- | :--- | :--- |
| `POST /api/v1/auth/login` | `permitAll` | `ADMIN_ORIGINS` |
| `/api/v1/auth/**` (resto) | `authenticated` | `ADMIN_ORIGINS` |
| `/api/v1/chat/**` | `permitAll` | `*` (Widget embebible) |
| `/api/v1/whatsapp/**` | `permitAll` | Meta Webhook |
| `GET /api/v1/images/file/**` | `permitAll` | `*` |
| `POST /api/v1/images/**` | `authenticated` | `ADMIN_ORIGINS` |
| `/actuator/health/**` | `permitAll` | Interno |
| `/actuator/**` (resto) | `hasRole('SUPER_ADMIN')` | `ADMIN_ORIGINS` |
| `/api/v1/admin/super/**` | `hasRole('SUPER_ADMIN')` | `ADMIN_ORIGINS` |
| `/api/v1/admin/**` | `authenticated` + `TenantSecurityContext` | `ADMIN_ORIGINS` |

---

## 4. Componentes Frontend (Angular — Zero `localStorage` / `sessionStorage`)

* **[auth.service.ts](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/frontend/src/app/services/auth.service.ts):** Sin `localStorage`, sin `sessionStorage` y sin *mock JWT*. Envía peticiones con `withCredentials: true` usando la cookie `HttpOnly` (`SMAKBOT_SESSION`) emitida por Spring Boot, e hidrata la sesión en memoria RAM mediante `GET /api/v1/auth/me`.
* **[jwt.interceptor.ts](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/frontend/src/app/interceptors/jwt.interceptor.ts):** Adjunta `withCredentials: true` a todas las peticiones hacia el backend y redirige a `/login` ante respuestas `401 Unauthorized`.
* **[auth.guard.ts](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/frontend/src/app/guards/auth.guard.ts):** Verifica asíncronamente la sesión mediante `authService.checkSession()` para proteger `/admin` incluso tras recargas de página.
* **[login.component.ts](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/frontend/src/app/components/login/login.component.ts):** Formulario limpio de producción sin credenciales pre-cargadas ni botones de autocompletado.

---

## 5. Cobertura de Pruebas

Suite automatizada: [MultiTenantSecurityAndSuperAdminTest.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/test/java/com/smakbot/core/infrastructure/adapter/in/web/MultiTenantSecurityAndSuperAdminTest.java)
- Verificación de bloqueo anti-IDOR en `TenantSecurityContext`.
- Verificación de inexistencia de backdoors hardcodeados en `AuthController`.
- Verificación de rate limit HTTP `429` tras 5 intentos fallidos.
- Verificación de bloqueo de login (`403`) cuando el tenant está suspendido.
- Verificación de fail-fast en `JwtTokenProvider` bajo perfil `prod`.
