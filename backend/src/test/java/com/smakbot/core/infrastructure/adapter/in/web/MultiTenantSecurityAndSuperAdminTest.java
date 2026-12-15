package com.smakbot.core.infrastructure.adapter.in.web;

import com.smakbot.core.domain.exception.BusinessRuleException;
import com.smakbot.core.infrastructure.adapter.in.web.dto.AuthResponse;
import com.smakbot.core.infrastructure.adapter.in.web.dto.ChangePasswordRequest;
import com.smakbot.core.infrastructure.adapter.in.web.dto.LoginRequest;
import com.smakbot.core.infrastructure.adapter.in.web.dto.SuperAdminDtos.*;
import com.smakbot.core.infrastructure.config.security.JwtAuthenticationFilter;
import com.smakbot.core.infrastructure.config.security.JwtTokenProvider;
import com.smakbot.core.infrastructure.config.security.TenantSecurityContext;
import com.smakbot.core.infrastructure.persistence.entity.TenantEntity;
import com.smakbot.core.infrastructure.persistence.entity.UserEntity;
import com.smakbot.core.infrastructure.persistence.repository.*;
import com.smakbot.core.infrastructure.service.redis.JwtBlacklistService;
import com.smakbot.core.infrastructure.service.redis.LoginRateLimitService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MultiTenantSecurityAndSuperAdminTest {

    @Mock private SpringDataUserRepository userRepository;
    @Mock private SpringDataTenantRepository tenantRepository;
    @Mock private SpringDataProductRepository productRepository;
    @Mock private SpringDataOrderRepository orderRepository;
    @Mock private SpringDataChatSessionRepository chatSessionRepository;
    @Mock private SpringDataWhatsAppConfigRepository whatsAppConfigRepository;
    @Mock private JwtBlacklistService jwtBlacklistService;
    @Mock private Environment mockEnv;

    private PasswordEncoder passwordEncoder;
    private JwtTokenProvider jwtTokenProvider;
    private LoginRateLimitService rateLimitService;
    private AuthController authController;
    private SuperAdminController superAdminController;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        jwtTokenProvider = new JwtTokenProvider("test-super-secure-jwt-secret-key-at-least-32-bytes-2026!", 3600000L);
        rateLimitService = new LoginRateLimitService(null, false, 5, 15);
        authController = new AuthController(
                userRepository, tenantRepository, passwordEncoder, jwtTokenProvider, jwtBlacklistService, rateLimitService
        );
        superAdminController = new SuperAdminController(
                tenantRepository, userRepository, productRepository, orderRepository,
                chatSessionRepository, whatsAppConfigRepository, passwordEncoder
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(String username, String role, String tenantId) {
        var principal = new JwtAuthenticationFilter.AuthenticatedUser(username, role, tenantId, username);
        var auth = new UsernamePasswordAuthenticationToken(
                principal, "token", List.of(new SimpleGrantedAuthority(role))
        );
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    @DisplayName("Aislamiento Multi-Tenant: Tenant Admin NO puede suplantar X-Tenant-ID de otro comercio")
    void testTenantAdminCannotSpoofHeaderTenantId() {
        authenticateAs("tienda-a-admin", "ROLE_TENANT_ADMIN", "tienda-a");

        String resolved = TenantSecurityContext.resolveAuthorizedTenantId("smak");
        assertEquals("tienda-a", resolved, "Tenant Admin debe quedar confinado al tenantId del JWT");

        assertThrows(AccessDeniedException.class,
                () -> TenantSecurityContext.assertResourceBelongsToTenant("smak", "tienda-a"));
    }

    @Test
    @DisplayName("Aislamiento Multi-Tenant: Super Admin puede operar sobre cualquier tenant indicado en X-Tenant-ID")
    void testSuperAdminCanSwitchTenantId() {
        authenticateAs("admin", "ROLE_SUPER_ADMIN", "smak");

        assertEquals("tienda-b", TenantSecurityContext.resolveAuthorizedTenantId("tienda-b"));
        assertDoesNotThrow(() -> TenantSecurityContext.assertResourceBelongsToTenant("tienda-b", "smak"));
    }

    @Test
    @DisplayName("Seguridad Auth: Sin backdoors hardcodeados — si el usuario no está en BD, rechaza login incluso con credenciales legacy")
    void testNoHardcodedBackdoorInLogin() {
        when(userRepository.findByUsernameIgnoreCase("admin")).thenReturn(Optional.empty());

        LoginRequest req = new LoginRequest();
        req.setUsername("admin");
        req.setPassword("123qwe...");

        ResponseEntity<?> res = authController.login(req, null);
        assertEquals(HttpStatus.UNAUTHORIZED, res.getStatusCode());
    }

    @Test
    @DisplayName("Seguridad Auth: Bloqueo por fuerza bruta (HTTP 429) tras 5 intentos fallidos")
    void testLoginRateLimitingBlocksAfterFiveFailures() {
        UserEntity user = new UserEntity(
                UUID.randomUUID(), "SMAK-Admin", passwordEncoder.encode("CorrectPass123"),
                "Admin SMAK", "ROLE_TENANT_ADMIN", "smak", true
        );
        when(userRepository.findByUsernameIgnoreCase("SMAK-Admin")).thenReturn(Optional.of(user));

        LoginRequest badReq = new LoginRequest();
        badReq.setUsername("SMAK-Admin");
        badReq.setPassword("WrongPass");

        for (int i = 0; i < 5; i++) {
            assertEquals(HttpStatus.UNAUTHORIZED, authController.login(badReq, null).getStatusCode());
        }

        // 6to intento bloqueado con 429 Too Many Requests
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, authController.login(badReq, null).getStatusCode());
    }

    @Test
    @DisplayName("Seguridad Auth: Tenant suspendido impide inicio de sesión de su Tenant Admin (HTTP 403)")
    void testSuspendedTenantBlocksLogin() {
        UserEntity user = new UserEntity(
                UUID.randomUUID(), "tienda-admin", passwordEncoder.encode("SecurePass99"),
                "Admin Tienda", "ROLE_TENANT_ADMIN", "tienda-suspendida", true
        );
        TenantEntity suspended = new TenantEntity();
        suspended.setId("tienda-suspendida");
        suspended.setName("Tienda Suspendida");
        suspended.setActive(false);

        when(userRepository.findByUsernameIgnoreCase("tienda-admin")).thenReturn(Optional.of(user));
        when(tenantRepository.findById("tienda-suspendida")).thenReturn(Optional.of(suspended));

        LoginRequest req = new LoginRequest();
        req.setUsername("tienda-admin");
        req.setPassword("SecurePass99");

        ResponseEntity<?> res = authController.login(req, null);
        assertEquals(HttpStatus.FORBIDDEN, res.getStatusCode());
    }

    @Test
    @DisplayName("Seguridad Auth: Login exitoso desde BD y cambio de contraseña con validación BCrypt")
    void testSuccessfulDbLoginAndChangePassword() {
        UserEntity user = new UserEntity(
                UUID.randomUUID(), "SMAK-Admin", passwordEncoder.encode("OldPass123!"),
                "Admin SMAK", "ROLE_TENANT_ADMIN", "smak", true
        );
        TenantEntity smak = new TenantEntity();
        smak.setId("smak");
        smak.setName("SMAK Muebles");
        smak.setActive(true);

        when(userRepository.findByUsernameIgnoreCase("SMAK-Admin")).thenReturn(Optional.of(user));
        when(tenantRepository.findById("smak")).thenReturn(Optional.of(smak));

        LoginRequest loginReq = new LoginRequest();
        loginReq.setUsername("SMAK-Admin");
        loginReq.setPassword("OldPass123!");

        ResponseEntity<?> loginRes = authController.login(loginReq, null);
        assertEquals(HttpStatus.OK, loginRes.getStatusCode());
        AuthResponse body = assertInstanceOf(AuthResponse.class, loginRes.getBody());
        assertTrue(jwtTokenProvider.validateToken(body.getToken()));
        assertEquals("ROLE_TENANT_ADMIN", jwtTokenProvider.getRole(body.getToken()));
        assertEquals("smak", jwtTokenProvider.getTenantId(body.getToken()));

        // Cambiar contraseña
        authenticateAs("SMAK-Admin", "ROLE_TENANT_ADMIN", "smak");
        ChangePasswordRequest pwdReq = new ChangePasswordRequest();
        pwdReq.setCurrentPassword("OldPass123!");
        pwdReq.setNewPassword("NewSuperPass456!");

        ResponseEntity<?> changeRes = authController.changePassword(pwdReq);
        assertEquals(HttpStatus.OK, changeRes.getStatusCode());
        assertTrue(passwordEncoder.matches("NewSuperPass456!", user.getPasswordHash()));
    }

    @Test
    @DisplayName("Seguridad JWT: Falla al iniciar en perfil 'prod' si JWT_SECRET está vacío")
    void testJwtProviderFailsFastInProdWithoutSecret() {
        when(mockEnv.getActiveProfiles()).thenReturn(new String[]{"prod"});
        assertThrows(IllegalStateException.class,
                () -> new JwtTokenProvider("", 3600000L, mockEnv));
    }

    @Test
    @DisplayName("Super Admin: Alta de nuevo Tenant con usuario Tenant Admin inicial en BD")
    void testSuperAdminCreateTenantWithInitialUser() {
        authenticateAs("admin", "ROLE_SUPER_ADMIN", "smak");

        when(tenantRepository.existsById("muebles-sur")).thenReturn(false);
        when(tenantRepository.save(any(TenantEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.existsByUsernameIgnoreCase("sur-admin")).thenReturn(false);
        when(userRepository.save(any(UserEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(whatsAppConfigRepository.existsById("muebles-sur")).thenReturn(false);

        UpsertTenantRequest req = new UpsertTenantRequest(
                "muebles-sur", "Muebles del Sur", "HN", "L.", "+504 9999-1111",
                true, "Muebles", null, null, "SUR-ORD",
                "sur-admin", "ClaveSegura2026!", "Admin Sur"
        );

        ResponseEntity<TenantSummaryDto> res = superAdminController.createTenant(req);
        assertEquals(HttpStatus.CREATED, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals("muebles-sur", res.getBody().id());
        verify(userRepository, times(1)).save(argThat(u ->
                "sur-admin".equals(u.getUsername())
                        && "ROLE_TENANT_ADMIN".equals(u.getRole())
                        && "muebles-sur".equals(u.getTenantId())
                        && passwordEncoder.matches("ClaveSegura2026!", u.getPasswordHash())
        ));
    }

    @Test
    @DisplayName("Super Admin: No puede eliminarse ni desactivarse a sí mismo")
    void testSuperAdminCannotSelfDeleteOrDeactivate() {
        authenticateAs("admin", "ROLE_SUPER_ADMIN", "smak");
        UUID adminId = UUID.randomUUID();
        UserEntity self = new UserEntity(adminId, "admin", "hash", "Super Admin", "ROLE_SUPER_ADMIN", null, true);
        when(userRepository.findById(adminId)).thenReturn(Optional.of(self));

        assertThrows(BusinessRuleException.class,
                () -> superAdminController.toggleUserStatus(adminId, new UserStatusRequest(false)));
        assertThrows(BusinessRuleException.class,
                () -> superAdminController.deleteUser(adminId));
    }

    @Test
    @DisplayName("Super Admin: Métricas globales consolidan tenants, ingresos, pedidos y sesiones")
    void testSuperAdminGlobalMetrics() {
        authenticateAs("admin", "ROLE_SUPER_ADMIN", "smak");

        TenantEntity t1 = new TenantEntity();
        t1.setId("smak");
        t1.setName("SMAK Muebles");
        t1.setActive(true);
        t1.setCurrency("L.");

        when(tenantRepository.findAll()).thenReturn(List.of(t1));
        when(whatsAppConfigRepository.findAll()).thenReturn(List.of());
        when(productRepository.countByTenantId("smak")).thenReturn(31L);
        when(productRepository.countByTenantIdAndActiveTrue("smak")).thenReturn(30L);
        when(userRepository.countByTenantId("smak")).thenReturn(1L);
        when(orderRepository.countByTenantId("smak")).thenReturn(12L);
        when(orderRepository.countByTenantIdAndStatusIgnoreCase("smak", "CANCELADO")).thenReturn(2L);
        when(orderRepository.sumConfirmedRevenueByTenantId("smak")).thenReturn(new BigDecimal("25400.00"));
        when(chatSessionRepository.countByTenantId("smak")).thenReturn(45L);
        when(userRepository.count()).thenReturn(2L);
        when(userRepository.countByActiveTrue()).thenReturn(2L);

        ResponseEntity<GlobalMetricsDto> res = superAdminController.getGlobalMetrics();
        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals(1L, res.getBody().activeTenants());
        assertEquals(31L, res.getBody().totalProducts());
        assertEquals(new BigDecimal("25400.00"), res.getBody().totalConfirmedRevenue());
        assertEquals(45L, res.getBody().totalChatSessions());
    }

    @Test
    @DisplayName("Seguridad Cookie HttpOnly: Login emite cookie HttpOnly SMAKBOT_SESSION y Logout la expira (sin localStorage)")
    void testHttpOnlySessionCookieOnLoginAndLogout() {
        UserEntity superUser = new UserEntity(
                UUID.randomUUID(), "kike2013edj@gmail.com", passwordEncoder.encode("123Qwe..."),
                "Super Administrador", "ROLE_SUPER_ADMIN", null, true
        );
        TenantEntity smak = new TenantEntity();
        smak.setId("smak");
        smak.setName("SMAK Muebles");
        smak.setActive(true);

        when(userRepository.findByUsernameIgnoreCase("kike2013edj@gmail.com")).thenReturn(Optional.of(superUser));
        when(tenantRepository.findAll()).thenReturn(List.of(smak));

        LoginRequest req = new LoginRequest();
        req.setUsername("kike2013edj@gmail.com");
        req.setPassword("123Qwe...");

        ResponseEntity<?> res = authController.login(req, null);
        assertEquals(HttpStatus.OK, res.getStatusCode());
        String setCookie = res.getHeaders().getFirst("Set-Cookie");
        assertNotNull(setCookie);
        assertTrue(setCookie.contains("SMAKBOT_SESSION="), "Debe emitir cookie SMAKBOT_SESSION");
        assertTrue(setCookie.contains("HttpOnly"), "La cookie debe llevar flag HttpOnly");

        ResponseEntity<?> logoutRes = authController.logout(null);
        assertEquals(HttpStatus.OK, logoutRes.getStatusCode());
        String clearCookie = logoutRes.getHeaders().getFirst("Set-Cookie");
        assertNotNull(clearCookie);
        assertTrue(clearCookie.contains("Max-Age=0"), "Logout debe expirar la cookie HttpOnly");
    }

    @Test
    @DisplayName("Super Admin: Permite crear otros Super Admins usando correo electrónico con BCrypt")
    void testSuperAdminCanCreateAnotherSuperAdminWithEmail() {
        authenticateAs("kike2013edj@gmail.com", "ROLE_SUPER_ADMIN", "smak");

        when(userRepository.existsByUsernameIgnoreCase("socio@empresa.com")).thenReturn(false);
        when(userRepository.save(any(UserEntity.class))).thenAnswer(inv -> {
            UserEntity u = inv.getArgument(0);
            u.setId(UUID.randomUUID());
            return u;
        });
        when(tenantRepository.findAll()).thenReturn(List.of());

        CreateUserRequest req = new CreateUserRequest(
                "socio@empresa.com", "SuperClave2026!", "Socio Super Admin",
                "ROLE_SUPER_ADMIN", null, true
        );

        ResponseEntity<UserSummaryDto> res = superAdminController.createUser(req);
        assertEquals(HttpStatus.CREATED, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals("socio@empresa.com", res.getBody().username());
        assertEquals("ROLE_SUPER_ADMIN", res.getBody().role());
        verify(userRepository, times(1)).save(argThat(u ->
                "socio@empresa.com".equals(u.getUsername())
                        && passwordEncoder.matches("SuperClave2026!", u.getPasswordHash())
        ));
    }
}
