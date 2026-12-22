-- V31: Unificar tiempo de entrega en todo Honduras a "1 a 3 días hábiles" en bot_rules y tenants.bot_persona

UPDATE bot_rules
SET response = REGEXP_REPLACE(
        REGEXP_REPLACE(
            REGEXP_REPLACE(
                response,
                'entre\s+1\s+y\s+2\s+d[ií]as\s+h[aá]biles(?:,\s*lo\s+m[aá]s\s+seguro)?',
                'entre 1 y 3 días hábiles',
                'gi'
            ),
            'entre\s+2\s+y\s+3\s+d[ií]as\s+h[aá]biles(?:,\s*lo\s+m[aá]s\s+seguro)?',
            'entre 1 y 3 días hábiles',
            'gi'
        ),
        '(?:de\s+)?(?:1\s*[-a]\s*2|2\s*[-a]\s*3|1\s*[-a]\s*4)\s+d[ií]as\s+h[aá]biles',
        '1 a 3 días hábiles',
        'gi'
    ),
    updated_at = NOW()
WHERE response ~* '(1\s*(y|-|a)\s*2|2\s*(y|-|a)\s*3|1\s*(y|-|a)\s*4)\s+d[ií]as';

UPDATE tenants
SET bot_persona = REGEXP_REPLACE(
        REGEXP_REPLACE(
            REGEXP_REPLACE(
                bot_persona,
                'entre\s+1\s+y\s+2\s+d[ií]as\s+h[aá]biles(?:,\s*lo\s+m[aá]s\s+seguro)?',
                'entre 1 y 3 días hábiles',
                'gi'
            ),
            'entre\s+2\s+y\s+3\s+d[ií]as\s+h[aá]biles(?:,\s*lo\s+m[aá]s\s+seguro)?',
            'entre 1 y 3 días hábiles',
            'gi'
        ),
        '(?:1\s*[-a]\s*2|2\s*[-a]\s*3|1\s*[-a]\s*4)\s+d[ií]as\s+h[aá]biles',
        '1 a 3 días hábiles',
        'gi'
    ),
    updated_at = NOW()
WHERE id = 'smak' AND bot_persona IS NOT NULL;
