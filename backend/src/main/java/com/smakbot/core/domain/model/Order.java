package com.smakbot.core.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Pedido confirmado (o cancelado con trazabilidad) persistido en PostgreSQL. */
public record Order(
        UUID id,
        String tenantId,
        String orderNumber,
        String customerName,
        String customerPhone,
        String deliveryAddress,
        Double gpsLatitude,
        Double gpsLongitude,
        String gpsMapUrl,
        String productSku,
        String productName,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal total,
        OrderStatus status,
        boolean requiresInvoice,
        String rtn,
        String businessName,
        String trackingNumber,
        String trackingCarrier,
        OffsetDateTime createdAt,
        String sourceChannel,
        String sourceSessionId,
        String clientIp,
        String cancellationReason,
        String cancelledBy,
        OffsetDateTime cancelledAt,
        List<OrderAuditEvent> auditHistory,
        boolean whatsappOnly,
        String shippingNotes,
        LocalDate scheduledDeliveryDate,
        String scheduledDeliverySlot,
        BigDecimal shippingCost,
        BigDecimal depositAmount,
        String customMessage,
        String referenceImageUrl,
        Map<String, Object> customAttributes
) {
    public Order {
        shippingCost = shippingCost == null ? BigDecimal.ZERO : shippingCost;
        depositAmount = depositAmount == null ? BigDecimal.ZERO : depositAmount;
        customAttributes = customAttributes == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(customAttributes));
    }

    /** Constructor retrocompatible de 30 argumentos (SMAK). */
    public Order(
            UUID id, String tenantId, String orderNumber, String customerName, String customerPhone,
            String deliveryAddress, Double gpsLatitude, Double gpsLongitude, String gpsMapUrl,
            String productSku, String productName, int quantity, BigDecimal unitPrice, BigDecimal total,
            OrderStatus status, boolean requiresInvoice, String rtn, String businessName,
            String trackingNumber, String trackingCarrier, OffsetDateTime createdAt,
            String sourceChannel, String sourceSessionId, String clientIp,
            String cancellationReason, String cancelledBy, OffsetDateTime cancelledAt,
            List<OrderAuditEvent> auditHistory, boolean whatsappOnly, String shippingNotes
    ) {
        this(id, tenantId, orderNumber, customerName, customerPhone, deliveryAddress,
                gpsLatitude, gpsLongitude, gpsMapUrl, productSku, productName, quantity, unitPrice, total,
                status, requiresInvoice, rtn, businessName, trackingNumber, trackingCarrier, createdAt,
                sourceChannel, sourceSessionId, clientIp, cancellationReason, cancelledBy, cancelledAt,
                auditHistory, whatsappOnly, shippingNotes,
                null, null, BigDecimal.ZERO, BigDecimal.ZERO, null, null, Map.of());
    }
    /** Constructor retrocompatible sin whatsappOnly / shippingNotes. */
    public Order(
            UUID id, String tenantId, String orderNumber, String customerName, String customerPhone,
            String deliveryAddress, Double gpsLatitude, Double gpsLongitude, String gpsMapUrl,
            String productSku, String productName, int quantity, BigDecimal unitPrice, BigDecimal total,
            OrderStatus status, boolean requiresInvoice, String rtn, String businessName,
            String trackingNumber, String trackingCarrier, OffsetDateTime createdAt,
            String sourceChannel, String sourceSessionId, String clientIp,
            String cancellationReason, String cancelledBy, OffsetDateTime cancelledAt,
            List<OrderAuditEvent> auditHistory
    ) {
        this(id, tenantId, orderNumber, customerName, customerPhone, deliveryAddress,
                gpsLatitude, gpsLongitude, gpsMapUrl, productSku, productName, quantity, unitPrice, total,
                status, requiresInvoice, rtn, businessName, trackingNumber, trackingCarrier, createdAt,
                sourceChannel, sourceSessionId, clientIp, cancellationReason, cancelledBy, cancelledAt,
                auditHistory, false, null);
    }
    public static Order fromDraft(String tenantId, CheckoutDraft d) {
        return fromDraft(tenantId, d, "WEB", null, null);
    }

    public static Order fromDraft(
            String tenantId,
            CheckoutDraft d,
            String sourceChannel,
            String sourceSessionId,
            String clientIp
    ) {
        String channelLabel = (sourceChannel != null && !sourceChannel.isBlank()) ? sourceChannel : "WEB";
        String invoiceNote = d.requiresInvoice
                ? "Factura RTN: " + d.rtn + (d.businessName != null ? " (" + d.businessName + ")" : "")
                : "Consumidor Final";
        String waAudit = d.whatsappOnly ? " · Obs: Solo recibe llamadas por WhatsApp" : "";
        String colorAudit = (d.selectedColor != null && !d.selectedColor.isBlank())
                ? " · Color: " + d.selectedColor.trim()
                : "";
        String initNote = "Pedido registrado en BD · Teléfono cliente: " + d.phone
                + " · Entrega: " + d.address
                + colorAudit
                + " · " + invoiceNote + waAudit;

        List<OrderAuditEvent> events = List.of(new OrderAuditEvent(
                "CREATED",
                OrderStatus.PENDIENTE.name(),
                Instant.now().toString(),
                initNote
        ));

        return new Order(
                null, tenantId, d.orderNumber, d.effectiveRecipient(), d.phone, d.address,
                d.location != null ? d.location.lat() : null,
                d.location != null ? d.location.lng() : null,
                d.location != null ? d.location.resolvedMapUrl() : null,
                d.productSku, d.productName, d.quantity, d.unitPrice, d.total,
                OrderStatus.PENDIENTE, d.requiresInvoice, d.rtn, d.businessName,
                null, "Cargo Expreso", null,
                channelLabel, sourceSessionId, clientIp,
                null, null, null, events,
                d.whatsappOnly, d.shippingNotes(),
                d.scheduledDeliveryDate, d.scheduledDeliverySlot,
                d.shippingCost, d.depositAmount, d.customMessage,
                d.referenceImageUrl, d.customAttributes
        );
    }

    public static Order cancelledFromDraft(
            String tenantId,
            CheckoutDraft d,
            String sourceChannel,
            String sourceSessionId,
            String clientIp,
            String cancellationReason
    ) {
        String channelLabel = (sourceChannel != null && !sourceChannel.isBlank()) ? sourceChannel : "WEB";
        String reason = (cancellationReason != null && !cancellationReason.isBlank())
                ? cancellationReason.trim()
                : "Cancelado por el cliente antes de despachar";
        OffsetDateTime now = OffsetDateTime.now();

        List<OrderAuditEvent> events = List.of(new OrderAuditEvent(
                "CANCELLED",
                OrderStatus.CANCELADO.name(),
                Instant.now().toString(),
                "Pedido cancelado en checkout · Teléfono cliente: " + d.phone + " · Motivo: " + reason
        ));

        return new Order(
                null, tenantId, d.orderNumber, d.effectiveRecipient(), d.phone, d.address,
                d.location != null ? d.location.lat() : null,
                d.location != null ? d.location.lng() : null,
                d.location != null ? d.location.resolvedMapUrl() : null,
                d.productSku, d.productName, d.quantity, d.unitPrice, d.total,
                OrderStatus.CANCELADO, d.requiresInvoice, d.rtn, d.businessName,
                null, "Cargo Expreso", null,
                channelLabel, sourceSessionId, clientIp,
                reason, "CLIENTE (" + channelLabel + ")", now, events
        );
    }

    public Order withStatus(OrderStatus newStatus, String newTracking, String newCarrier) {
        return withStatusUpdate(newStatus, newTracking, newCarrier, null, "ADMIN");
    }

    public Order withStatusUpdate(
            OrderStatus newStatus,
            String newTracking,
            String newCarrier,
            String newCancellationReason,
            String actor
    ) {
        return withStatusUpdate(newStatus, newTracking, newCarrier, newCancellationReason, actor, null, null);
    }

    public Order withStatusUpdate(
            OrderStatus newStatus,
            String newTracking,
            String newCarrier,
            String newCancellationReason,
            String actor,
            Boolean newWhatsappOnly,
            String newShippingNotes
    ) {
        OrderStatus effectiveStatus = newStatus != null ? newStatus : this.status;
        String effectiveTracking = (newTracking != null && !newTracking.isBlank()) ? newTracking.trim() : trackingNumber;
        String effectiveCarrier = (newCarrier != null && !newCarrier.isBlank()) ? newCarrier.trim() : (trackingCarrier != null ? trackingCarrier : "Cargo Expreso");
        boolean effectiveWhatsappOnly = newWhatsappOnly != null ? newWhatsappOnly : this.whatsappOnly;
        String effectiveShippingNotes = newShippingNotes != null
                ? (newShippingNotes.isBlank() ? null : newShippingNotes.trim())
                : (effectiveWhatsappOnly && (shippingNotes == null || shippingNotes.isBlank())
                        ? "Solo recibe llamadas por WhatsApp"
                        : shippingNotes);

        String effectiveReason = cancellationReason;
        String effectiveCancelledBy = cancelledBy;
        OffsetDateTime effectiveCancelledAt = cancelledAt;

        if (effectiveStatus == OrderStatus.CANCELADO) {
            if (newCancellationReason != null && !newCancellationReason.isBlank()) {
                effectiveReason = newCancellationReason.trim();
            }
            if (effectiveCancelledBy == null || (actor != null && !actor.isBlank())) {
                effectiveCancelledBy = (actor != null && !actor.isBlank()) ? actor : "ADMIN";
            }
            if (effectiveCancelledAt == null) {
                effectiveCancelledAt = OffsetDateTime.now();
            }
        }

        List<OrderAuditEvent> updatedEvents = auditHistory != null ? new ArrayList<>(auditHistory) : new ArrayList<>();
        StringBuilder note = new StringBuilder();
        note.append("Estado cambiado a ").append(effectiveStatus.name())
                .append(" por ").append(actor != null && !actor.isBlank() ? actor : "SISTEMA");
        if (effectiveTracking != null && !effectiveTracking.isBlank() && effectiveStatus != OrderStatus.CANCELADO) {
            note.append(" · Guía: ").append(effectiveTracking).append(" (").append(effectiveCarrier).append(")");
        }
        if (effectiveShippingNotes != null && !effectiveShippingNotes.isBlank()) {
            note.append(" · Obs: ").append(effectiveShippingNotes);
        }
        if (effectiveStatus == OrderStatus.CANCELADO && effectiveReason != null) {
            note.append(" · Motivo: ").append(effectiveReason);
        }
        updatedEvents.add(new OrderAuditEvent(
                effectiveStatus == OrderStatus.CANCELADO ? "CANCELLED" : "STATUS_UPDATED",
                effectiveStatus.name(),
                Instant.now().toString(),
                note.toString()
        ));

        return new Order(
                id, tenantId, orderNumber, customerName, customerPhone, deliveryAddress,
                gpsLatitude, gpsLongitude, gpsMapUrl, productSku, productName, quantity, unitPrice, total,
                effectiveStatus, requiresInvoice, rtn, businessName,
                effectiveTracking, effectiveCarrier, createdAt,
                sourceChannel, sourceSessionId, clientIp,
                effectiveReason, effectiveCancelledBy, effectiveCancelledAt,
                List.copyOf(updatedEvents),
                effectiveWhatsappOnly, effectiveShippingNotes,
                scheduledDeliveryDate, scheduledDeliverySlot, shippingCost, depositAmount,
                customMessage, referenceImageUrl, customAttributes
        );
    }
}
