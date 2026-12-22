-- V32: Limpiar rule-envios para respuesta parejo de 1 a 3 días hábiles en todo Honduras (sin división por ciudades)

UPDATE bot_rules
SET response = 'Tenemos envío gratis a domicilio en todo Honduras con Cargo Expreso y pago contra entrega. El tiempo estimado de entrega es de 1 a 3 días hábiles. Ten en cuenta que son fechas aproximadas sujetas a la ruta de Cargo Expreso, por lo que no podemos comprometernos al 100% con un día exacto.',
    updated_at = NOW()
WHERE id = 'rule-envios' AND tenant_id = 'smak';
