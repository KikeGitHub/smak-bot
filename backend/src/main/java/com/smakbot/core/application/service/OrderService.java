package com.smakbot.core.application.service;

import com.smakbot.core.domain.exception.BusinessRuleException;
import com.smakbot.core.domain.exception.ResourceNotFoundException;
import com.smakbot.core.domain.model.Order;
import com.smakbot.core.domain.model.OrderStatus;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.ports.in.ManageOrderUseCase;
import com.smakbot.core.domain.ports.out.OrderRepositoryPort;
import com.smakbot.core.domain.ports.out.ProductRepositoryPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderService implements ManageOrderUseCase {

    private final OrderRepositoryPort orderRepo;
    private final ProductRepositoryPort productRepo;

    @Autowired
    public OrderService(OrderRepositoryPort orderRepo, ProductRepositoryPort productRepo) {
        this.orderRepo = orderRepo;
        this.productRepo = productRepo;
    }

    public OrderService(OrderRepositoryPort orderRepo) {
        this(orderRepo, null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Order> listOrders(String tenantId) {
        return orderRepo.findByTenant(tenantId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Order> findByNumberOrTracking(String tenantId, String code) {
        return orderRepo.findByNumberOrTracking(tenantId, code);
    }

    @Override
    @Transactional
    public Order updateStatus(String tenantId, UUID orderId, OrderStatus status, String trackingNumber, String carrier) {
        return updateStatus(tenantId, orderId, status, trackingNumber, carrier, null);
    }

    @Override
    @Transactional
    public Order updateStatus(
            String tenantId,
            UUID orderId,
            OrderStatus status,
            String trackingNumber,
            String carrier,
            String cancellationReason
    ) {
        return updateStatus(tenantId, orderId, status, trackingNumber, carrier, cancellationReason, null, null);
    }

    @Override
    @Transactional
    public Order updateStatus(
            String tenantId,
            UUID orderId,
            OrderStatus status,
            String trackingNumber,
            String carrier,
            String cancellationReason,
            Boolean whatsappOnly,
            String shippingNotes
    ) {
        Order existing = orderRepo.findById(tenantId, orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido no encontrado: " + orderId));

        if (status == OrderStatus.CANCELADO && (cancellationReason == null || cancellationReason.trim().length() < 4)) {
            throw new BusinessRuleException("El motivo de cancelación es obligatorio para cancelar un pedido.");
        }

        // B3: Al marcar como Despachado (EN_CAMINO), el número de guía es obligatorio
        String effectiveTracking = (trackingNumber != null && !trackingNumber.isBlank())
                ? trackingNumber.trim()
                : existing.trackingNumber();
        if (status == OrderStatus.EN_CAMINO && (effectiveTracking == null || effectiveTracking.isBlank())) {
            throw new BusinessRuleException("El número de guía de Cargo Expreso es obligatorio para marcar un pedido como Despachado.");
        }

        // B4: Empresa de envío fija en Cargo Expreso si viene vacía
        String effectiveCarrier = (carrier != null && !carrier.isBlank()) ? carrier.trim() : "Cargo Expreso";

        // Si se cancela desde estado PENDIENTE o EN_CAMINO, reponer inventario atómicamente en PostgreSQL
        if (status == OrderStatus.CANCELADO
                && existing.status() != OrderStatus.CANCELADO
                && existing.status() != OrderStatus.ENTREGADO
                && productRepo != null
                && existing.productSku() != null) {
            for (String rawSku : existing.productSku().split("\\s*\\+\\s*")) {
                String cleanSku = rawSku.trim();
                if (!cleanSku.isEmpty()) {
                    productRepo.findFreshBySku(tenantId, cleanSku)
                            .ifPresent(prod -> productRepo.restoreStock(tenantId, prod.id(), existing.quantity()));
                }
            }
        }

        Order updated = existing.withStatusUpdate(
                status, trackingNumber, effectiveCarrier, cancellationReason, "ADMIN", whatsappOnly, shippingNotes
        );
        return orderRepo.save(updated);
    }
}
