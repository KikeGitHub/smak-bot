package com.smakbot.core.domain.model;

/** Credenciales de WhatsApp Cloud API y alertas comerciales de un tenant. */
public record WhatsAppConfig(
        String tenantId,
        String phoneNumberId,
        String wabaId,
        String accessToken,
        String verifyToken,
        String appSecret,
        String salesAlertPhone,
        boolean handoffAlertEnabled
) {
    /** Constructor retrocompatible sin configuración de alertas de handoff. */
    public WhatsAppConfig(
            String tenantId,
            String phoneNumberId,
            String wabaId,
            String accessToken,
            String verifyToken,
            String appSecret
    ) {
        this(tenantId, phoneNumberId, wabaId, accessToken, verifyToken, appSecret, null, true);
    }
}
