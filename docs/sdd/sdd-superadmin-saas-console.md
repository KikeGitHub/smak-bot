# SDD: Consola Super Admin SaaS (Gestión Multi-Tenant, Usuarios y Métricas)

- **Documento:** `/docs/sdd/sdd-superadmin-saas-console.md`
- **Módulo:** `smakbot-core :: SuperAdminController` + `frontend :: SuperAdminService & AdminDashboardComponent`
- **ADR Relacionado:** [ADR-008](../adr/ADR-008-multitenant-security-jwt-hardening-and-superadmin-saas.md)
- **Fecha:** 2026-12-15
- **Estado:** IMPLEMENTADO Y VERIFICADO

---

## 1. Propósito del Módulo

Proveer al propietario de la plataforma (`ROLE_SUPER_ADMIN`) una consola centralizada para operar SMAKBOT como producto SaaS comercial:
1. Visualizar KPIs globales y comparativos por comercio cliente.
2. Dar de alta, editar, suspender/reactivar comercios (`tenants`) y conectar sus credenciales de WhatsApp Cloud API (`whatsapp_configs`).
3. Administrar el ciclo de vida completo de cuentas de usuario (`app_users`) con encriptación BCrypt.
4. Acceder al espacio operativo (catálogo, reglas, campañas, pedidos) de cualquier tenant con un solo clic.

---

## 2. Contrato de API Backend (`/api/v1/admin/super`)

Controlador: [SuperAdminController.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/main/java/com/smakbot/core/infrastructure/adapter/in/web/SuperAdminController.java)  
DTOs: [SuperAdminDtos.java](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/backend/src/main/java/com/smakbot/core/infrastructure/adapter/in/web/dto/SuperAdminDtos.java)  
Protección: `@PreAuthorize("hasRole('SUPER_ADMIN')")` + regla en `SecurityConfig`.

### 2.1. Métricas Globales
* `GET /api/v1/admin/super/metrics` -> `GlobalMetricsDto`
  * Totales consolidados: `totalTenants`, `activeTenants`, `suspendedTenants`, `totalUsers`, `activeUsers`, `totalProducts`, `totalOrders`, `totalConfirmedRevenue`, `totalChatSessions`, `whatsappConfiguredTenants`.
  * Desglose por comercio (`tenants: TenantMetricDto[]`): productos activos/totales, usuarios, sesiones de chat, pedidos, cancelaciones, ingresos confirmados, bandera de canal WhatsApp y fecha del último pedido.

### 2.2. CRUD de Tenants y Canal WhatsApp
| Método | Endpoint | Acción |
| :--- | :--- | :--- |
| `GET` | `/api/v1/admin/super/tenants` | Lista todos los tenants (activos y suspendidos) con estadísticas de uso. |
| `POST` | `/api/v1/admin/super/tenants` | Crea nuevo tenant (validación de slug único) y opcionalmente crea en la misma transacción su primer usuario `ROLE_TENANT_ADMIN`. |
| `PUT` | `/api/v1/admin/super/tenants/{id}` | Actualiza datos comerciales, `botPersona`, `scopePolicy` y `orderPrefix`. |
| `PATCH` | `/api/v1/admin/super/tenants/{id}/status` | Activa o suspende un tenant (`{ "active": false }`). Suspender detiene inmediatamente el acceso del Tenant Admin y el procesamiento de mensajes en `SalesEngineService`. |
| `GET` | `/api/v1/admin/super/tenants/{id}/whatsapp` | Consulta configuración Meta Cloud API devolviendo `accessTokenMasked` (nunca el token crudo). |
| `PUT` | `/api/v1/admin/super/tenants/{id}/whatsapp` | Registra o actualiza `phoneNumberId`, `wabaId`, `verifyToken`, `accessToken` y `appSecret` del tenant. |

### 2.3. CRUD de Usuarios (`app_users`)
| Método | Endpoint | Acción |
| :--- | :--- | :--- |
| `GET` | `/api/v1/admin/super/users?tenantId=` | Lista todos los usuarios sin exponer `passwordHash`. |
| `POST` | `/api/v1/admin/super/users` | Crea usuario (`ROLE_SUPER_ADMIN` o `ROLE_TENANT_ADMIN`), valida contraseña >= 8 chars y `tenantId` existente, guarda hash BCrypt. |
| `PUT` | `/api/v1/admin/super/users/{id}` | Edita nombre, rol, tenant asignado y estado activo (impide auto-degradación o auto-desactivación). |
| `PATCH` | `/api/v1/admin/super/users/{id}/password` | Restablece contraseña de cualquier usuario con BCrypt. |
| `PATCH` | `/api/v1/admin/super/users/{id}/status` | Activa/desactiva acceso de una cuenta (protege contra auto-desactivación). |
| `DELETE` | `/api/v1/admin/super/users/{id}` | Elimina cuenta de usuario (protege contra auto-eliminación). |

---

## 3. Diseño de Interfaz Frontend (Angular Standalone)

Archivos:
- Servicio HTTP: [super-admin.service.ts](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/frontend/src/app/services/super-admin.service.ts)
- Componente Dashboard: [admin-dashboard.component.ts](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/frontend/src/app/components/admin-dashboard/admin-dashboard.component.ts) y [admin-dashboard.component.html](file:///c:/Users/kike2/OneDrive/Escritorio/SWAP/SMAK_chat-bot/smakbot-demo/frontend/src/app/components/admin-dashboard/admin-dashboard.component.html)

### Vistas Exclusivas de Super Admin (`*ngIf="authService.isSuperAdmin()"`)
1. **📊 Métricas SaaS (`super-metrics`):**
   - Grid de 6 tarjetas KPI globales.
   - Tabla comparativa de tenants con botón directo **"Administrar →"** que cambia el workspace activo (`tenantId`) y abre su catálogo/pedidos.
2. **🏢 Gestión de Tenants (`super-tenants`):**
   - Buscador + filtro de estado (`Todos`, `Activos`, `Suspendidos`).
   - Modal de alta/edición de comercio con sección integrada de **Onboarding de Usuario Administrador Inicial**.
   - Modal dedicado de configuración **WhatsApp Cloud API** por comercio.
   - Switch interactivo Activo / Suspendido con confirmación.
3. **👥 Usuarios y Roles (`super-users`):**
   - Buscador + filtro por comercio o solo Super Admins.
   - Modal de creación/edición de usuarios con selector de rol y tenant.
   - Modal de restablecimiento rápido de contraseña y acciones de activar/desactivar/eliminar.

### Utilidad Transversal (Todos los Roles)
- **🔐 Cambiar Mi Contraseña:** Botón `🔑 Contraseña` en el encabezado del panel conectado a `POST /api/v1/auth/change-password`.
