package com.smakbot.core.domain.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Borrador de pedido mientras el cliente recorre el checkout conversacional.
 * Se serializa como JSON dentro de {@code chat_sessions.session_data} y Redis.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class CheckoutDraft {
    public String orderNumber;
    public String productSku;
    public String productName;
    public BigDecimal unitPrice = BigDecimal.ZERO;
    public int quantity = 1;
    public boolean quantityConfirmed = false;
    public String quantityLabel = "";
    public BigDecimal total = BigDecimal.ZERO;
    public String name = "";
    public String recipientName = "";
    public String address = "";
    public boolean agencyPickup;
    public String phone = "";
    public String postalCode;
    public GeoLocation location;
    public boolean invoiceAnswered = false;
    public boolean requiresInvoice;
    public String rtn;
    public String businessName;
    public String pendingAlternativeProductSku;
    /** El teléfono del cliente solo recibe llamadas por WhatsApp (sin línea activa). */
    public boolean whatsappOnly;
    /** Ciudad/zona de entrega mencionada antes de dar la dirección completa (ej. "San Pedro Sula"). */
    public String addressHint;
    /** Edición en curso desde el resumen: "ASK" mientras el cliente elige qué dato cambiar. */
    public String pendingEdit;
    /** Variante o color elegido por el cliente para este producto (ej. "Negro/Negro", "Rosa/Blanco"). */
    public String selectedColor;
    /** Campos opcionales para verticales bajo pedido / programación (ej. Pastelería CDMX). */
    public LocalDate scheduledDeliveryDate;
    public String scheduledDeliverySlot;
    public BigDecimal shippingCost = BigDecimal.ZERO;
    public BigDecimal depositAmount = BigDecimal.ZERO;
    public String customMessage;
    public String referenceImageUrl;
    public Map<String, Object> customAttributes = new LinkedHashMap<>();

    /** Nombre del producto incluyendo variante/color si el cliente eligió uno. */
    public String effectiveProductLabel() {
        String base = (productName != null) ? productName : "";
        if (selectedColor != null && !selectedColor.isBlank()) {
            return base + " (Color: " + selectedColor.trim() + ")";
        }
        return base;
    }

    /** Observación para la guía de Cargo Expreso derivada de los datos del cliente. */
    public String shippingNotes() {
        StringBuilder sb = new StringBuilder();
        if (selectedColor != null && !selectedColor.isBlank()) {
            sb.append("Color: ").append(selectedColor.trim());
        }
        if (whatsappOnly) {
            if (!sb.isEmpty()) {
                sb.append(" · ");
            }
            sb.append("Solo recibe llamadas por WhatsApp");
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    public static CheckoutDraft start(Product product, int quantity, String orderNumber) {
        return start(product, quantity, orderNumber, quantity > 1);
    }

    public static CheckoutDraft start(Product product, int quantity, String orderNumber, boolean quantityExplicit) {
        CheckoutDraft d = new CheckoutDraft();
        d.orderNumber = orderNumber;
        d.applyProduct(product);
        d.quantity = Math.max(1, quantity);
        d.quantityConfirmed = quantityExplicit;
        if (quantityExplicit) {
            d.quantityLabel = d.quantity + (d.quantity == 1 ? " unidad" : " unidades");
        }
        d.recalculate();
        return d;
    }

    public void applyProduct(Product product) {
        if (this.productSku != null && product.sku() != null
                && !this.productSku.equalsIgnoreCase(product.sku())) {
            this.selectedColor = null;
        }
        this.productSku = product.sku();
        this.productName = product.name();
        this.unitPrice = product.salePrice();
        this.pendingAlternativeProductSku = null;
        recalculate();
    }

    public void addProductBundle(Product additionalProduct) {
        this.productName = this.productName + " + " + additionalProduct.name();
        this.productSku = this.productSku + " + " + additionalProduct.sku();
        this.total = this.total.add(additionalProduct.salePrice());
        this.quantityLabel = (this.quantityLabel != null && !this.quantityLabel.isBlank())
                ? this.quantityLabel + " + 1 unid. " + additionalProduct.name()
                : this.quantity + " unid. + 1 unid. " + additionalProduct.name();
        this.pendingAlternativeProductSku = null;
    }

    public void recalculate() {
        BigDecimal base = unitPrice.multiply(BigDecimal.valueOf(quantity));
        BigDecimal ship = shippingCost != null ? shippingCost : BigDecimal.ZERO;
        this.total = base.add(ship);
    }

    public String effectiveQuantityLabel() {
        return (quantityLabel == null || quantityLabel.isBlank()) ? quantity + " unid." : quantityLabel;
    }

    public String effectiveRecipient() {
        return (recipientName == null || recipientName.isBlank()) ? name : recipientName;
    }
}
