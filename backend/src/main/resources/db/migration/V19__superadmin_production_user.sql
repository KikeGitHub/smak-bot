-- ============================================================================
-- V19: Usuario Super Admin único de producción (kike2013edj@gmail.com)
-- Elimina la cuenta seed 'admin' y deja únicamente al propietario como Super Admin.
-- La contraseña se almacena exclusivamente como hash BCrypt (coste 10).
-- ============================================================================

DELETE FROM app_users WHERE LOWER(username) = 'admin';

INSERT INTO app_users (id, username, password_hash, full_name, role, tenant_id, is_active, created_at, updated_at)
VALUES (
    gen_random_uuid(),
    'kike2013edj@gmail.com',
    '$2a$10$.XY9Vgh1IDh/vox4pSro7.XxwejYWMfpHRQNEEhfyzFTe5y5olwpm',
    'Super Administrador',
    'ROLE_SUPER_ADMIN',
    NULL,
    TRUE,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
)
ON CONFLICT (username) DO UPDATE SET
    password_hash = EXCLUDED.password_hash,
    full_name = EXCLUDED.full_name,
    role = 'ROLE_SUPER_ADMIN',
    tenant_id = NULL,
    is_active = TRUE,
    updated_at = CURRENT_TIMESTAMP;
