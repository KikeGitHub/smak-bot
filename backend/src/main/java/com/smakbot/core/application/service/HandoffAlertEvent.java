package com.smakbot.core.application.service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Payload de alerta en tiempo real emitido vía SSE y formateado para WhatsApp
 * cuando una sesión escala a atención humana (CheckoutStep.HUMAN).
 */
public record HandoffAlertEvent(
        String tenantId,
        String sessionId,
        String channel,
        String customerName,
        String customerPhone,
        String customerAddress,
        String reason,
        String summary,
        String productName,
        Integer quantity,
        String estimatedTotal,
        List<String> recentMessages,
        String whatsappDirectLink,
        OffsetDateTime timestamp
) {
}
