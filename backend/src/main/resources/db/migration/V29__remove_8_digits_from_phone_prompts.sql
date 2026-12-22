-- V29: Quitar la especificación de "8 dígitos" en los prompts de teléfono de checkout_prompts

UPDATE checkout_prompts
SET prompt_text = 'Dirección registrada. ¿A qué número telefónico te contactará Cargo Expreso? Si ese número solo recibe llamadas por WhatsApp, avísanos para dejarlo indicado en tu guía.',
    updated_at = NOW()
WHERE step_key = 'ASK_PHONE';

UPDATE checkout_prompts
SET label = 'Teléfono inválido',
    prompt_text = 'Por favor indícanos un número telefónico válido para que Cargo Expreso pueda contactarte. Si solo recibe llamadas por WhatsApp, avísanos para indicarlo en la guía:',
    updated_at = NOW()
WHERE step_key = 'INVALID_PHONE';
