-- V36: Semilla del tenant piloto de pastelería artesanal en CDMX (MXN / BAKERY_SCHEDULED)
-- Completamente aislado del tenant 'smak' (cero cambios en SMAK).

INSERT INTO tenants (
    id, name, country, currency, phone_contact, is_active, business_type,
    bot_persona, scope_policy, order_prefix, vertical, delivery_zones_json,
    deposit_percent, max_daily_orders, min_lead_days, default_carrier,
    privacy_policy_url, plan_tier, monthly_token_limit
)
VALUES (
    'pasteleria-cdmx',
    'Dulce Atelier CDMX',
    'MX',
    'MXN',
    '+52 55 1234 5678',
    TRUE,
    'Pastelería artesanal y pasteles personalizados en Ciudad de México',
    'Eres la asesora de ventas oficial de Dulce Atelier CDMX en México. Trato cálido, amable y profesional en español mexicano. Todos los precios están en pesos mexicanos ($ MXN). Los pedidos requieren 50% de anticipo para apartar fecha.',
    'Solo atendemos consultas de pasteles, postres, personalización, zonas de entrega en CDMX y pedidos de Dulce Atelier CDMX.',
    'PAST-ORD',
    'BAKERY_SCHEDULED',
    '[
      {"zone":"Roma / Condesa / Juárez / Cuauhtémoc","postalPrefixes":["067","061","066","065"],"keywords":["roma","condesa","juarez","cuauhtemoc"],"shippingCost":90},
      {"zone":"Polanco / Anzures / Miguel Hidalgo","postalPrefixes":["115","113","114"],"keywords":["polanco","anzures","miguel hidalgo","lomas"],"shippingCost":110},
      {"zone":"Del Valle / Narvarte / Nápoles / Benito Juárez","postalPrefixes":["031","030","038","039"],"keywords":["del valle","narvarte","napoles","benito juarez","portales"],"shippingCost":100},
      {"zone":"Coyoacán / San Ángel / Pedregal","postalPrefixes":["040","041","043","010","019"],"keywords":["coyoacan","san angel","pedregal","churubusco"],"shippingCost":130},
      {"zone":"Santa Fe / Interlomas","postalPrefixes":["053","012","527"],"keywords":["santa fe","interlomas","cuajimalpa"],"shippingCost":160},
      {"zone":"Recolección en Sucursal Roma Norte","postalPrefixes":[],"keywords":["sucursal","recoger","recoleccion","pickup","tienda"],"shippingCost":0}
    ]'::jsonb,
    50,
    12,
    1,
    'Reparto propio CDMX',
    '/privacidad',
    'STARTER',
    2000000
)
ON CONFLICT (id) DO NOTHING;

INSERT INTO products (
    tenant_id, sku, name, description, regular_price, sale_price, stock,
    dimensions, weight_limit, colors, category, keywords, images,
    vertical_attributes, is_active
)
VALUES
(
    'pasteleria-cdmx', 'PAST-001', 'Pastel Tres Leches Frutos Rojos (12 personas)',
    'Bizcocho artesanal bañado en tres leches de vainilla de Papantla, relleno de compota natural de frutos rojos y crema batida ligera. Requiere 24 horas de anticipación.',
    780.00, 720.00, 50,
    '22 cm diámetro (12 porciones)', '1.8 kg aprox.', 'Blanco con frutos rojos', 'Pasteles Clásicos',
    '["pastel","tres leches","frutos rojos","cumpleanos","12 personas","clasico"]'::jsonb,
    '["https://images.unsplash.com/photo-1565958011703-44f9829ba187?auto=format&fit=crop&w=900&q=85"]'::jsonb,
    '{"servings":"12 personas","flavors":["Vainilla","Chocolate","Red Velvet"],"fillings":["Frutos rojos","Durazno","Cajeta"],"frosting":"Crema batida artesanal","leadDays":1}'::jsonb,
    TRUE
),
(
    'pasteleria-cdmx', 'PAST-002', 'Pastel Personalizado Buttercream Vintage (20 personas)',
    'Pastel de diseño vintage con duyado en buttercream suizo, paleta de colores a elegir y dedicatoria personalizada incluida. Ideal para cumpleaños y aniversarios.',
    1350.00, 1250.00, 50,
    '26 cm diámetro (20 porciones)', '3.0 kg aprox.', 'Pastel personalizable (rosa, lila, crema, azul)', 'Pasteles Personalizados',
    '["pastel","personalizado","vintage","buttercream","20 personas","cumpleanos","diseno"]'::jsonb,
    '["https://images.unsplash.com/photo-1578985545062-69928b1d9587?auto=format&fit=crop&w=900&q=85"]'::jsonb,
    '{"servings":"20 personas","flavors":["Chocolate belga","Vainilla","Zanahoria","Limón con amapola"],"fillings":["Ganache de chocolate","Queso crema","Frambuesa","Nutella"],"frosting":"Buttercream suizo","leadDays":2}'::jsonb,
    TRUE
),
(
    'pasteleria-cdmx', 'PAST-003', 'Pastel Chocolate Belga y Avellana (10 personas)',
    'Pan húmedo de cacao 70%, relleno de praliné de avellana y ganache semiamargo. Disponible para pedido con 24 horas de anticipación.',
    690.00, 650.00, 50,
    '20 cm diámetro (10 porciones)', '1.5 kg aprox.', 'Chocolate oscuro con avellanas', 'Pasteles Clásicos',
    '["pastel","chocolate","avellana","nutella","10 personas","ganache"]'::jsonb,
    '["https://images.unsplash.com/photo-1606890737304-57a1ca8a5b62?auto=format&fit=crop&w=900&q=85"]'::jsonb,
    '{"servings":"10 personas","flavors":["Chocolate belga 70%"],"fillings":["Praliné de avellana","Ganache semiamargo"],"frosting":"Ganache brillante","leadDays":1}'::jsonb,
    TRUE
)
ON CONFLICT (tenant_id, sku) DO NOTHING;

INSERT INTO tenant_marketing_configs (tenant_id, tracking_enabled, consent_required)
VALUES ('pasteleria-cdmx', FALSE, TRUE)
ON CONFLICT (tenant_id) DO NOTHING;
