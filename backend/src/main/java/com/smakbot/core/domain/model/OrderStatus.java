package com.smakbot.core.domain.model;

public enum OrderStatus {
    // Estados históricos SMAK (100% retrocompatibles)
    PENDIENTE("Pendiente de despacho en bodega"),
    EN_CAMINO("En camino a tu domicilio"),
    ENTREGADO("Entregado con éxito"),
    CANCELADO("Cancelado"),

    // Estados ampliados para ventas bajo pedido / programación / anticipos (ej. Pastelería MXN)
    SOLICITUD_RECIBIDA("Solicitud recibida"),
    EN_REVISION("En revisión"),
    PENDIENTE_ANTICIPO("Pendiente de anticipo"),
    CONFIRMADA("Confirmada"),
    EN_PREPARACION("En preparación"),
    LISTA_PARA_ENTREGA("Lista para entrega");

    private final String label;

    OrderStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
