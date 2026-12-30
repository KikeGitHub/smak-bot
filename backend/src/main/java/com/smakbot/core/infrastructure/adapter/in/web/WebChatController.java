package com.smakbot.core.infrastructure.adapter.in.web;

import com.smakbot.core.application.service.TurnProgressPublisher;
import com.smakbot.core.domain.model.BotReply;
import com.smakbot.core.domain.model.Channel;
import com.smakbot.core.domain.model.GeoLocation;
import com.smakbot.core.domain.model.IncomingMessage;
import com.smakbot.core.domain.model.Order;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.ports.in.ManageOrderUseCase;
import com.smakbot.core.domain.ports.in.ProcessMessageUseCase;
import com.smakbot.core.domain.ports.out.ChatSessionRepositoryPort;
import com.smakbot.core.infrastructure.adapter.in.web.dto.ChatMessageRequest;
import com.smakbot.core.infrastructure.adapter.in.web.dto.ChatMessageResponse;
import com.smakbot.core.infrastructure.adapter.in.web.dto.OrderTrackingResponse;
import com.smakbot.core.infrastructure.adapter.in.web.dto.ResetSessionRequest;
import com.smakbot.core.infrastructure.persistence.entity.MarketingAttributionEntity;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataMarketingAttributionRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/chat")
@Tag(name = "Web Chat Widget", description = "Endpoints para el widget conversacional integrado en sitios web")
public class WebChatController {

    private static final Logger log = LoggerFactory.getLogger(WebChatController.class);
    private static final long STREAM_TIMEOUT_MS = 35_000L;

    private final ProcessMessageUseCase processMessageUseCase;
    private final ManageOrderUseCase manageOrderUseCase;
    private final ChatSessionRepositoryPort sessionRepositoryPort;
    private final Executor streamExecutor;
    private SpringDataMarketingAttributionRepository attributionRepository;

    @Autowired(required = false)
    public void setAttributionRepository(SpringDataMarketingAttributionRepository attributionRepository) {
        this.attributionRepository = attributionRepository;
    }

    public WebChatController(ProcessMessageUseCase processMessageUseCase,
                             ManageOrderUseCase manageOrderUseCase,
                             ChatSessionRepositoryPort sessionRepositoryPort) {
        this(processMessageUseCase, manageOrderUseCase, sessionRepositoryPort,
                Executors.newCachedThreadPool(r -> {
                    Thread t = new Thread(r, "webchat-sse-worker");
                    t.setDaemon(true);
                    return t;
                }));
    }

    @Autowired
    public WebChatController(ProcessMessageUseCase processMessageUseCase,
                             ManageOrderUseCase manageOrderUseCase,
                             ChatSessionRepositoryPort sessionRepositoryPort,
                             @Qualifier("whatsappTaskExecutor") ObjectProvider<Executor> executorProvider) {
        this(processMessageUseCase, manageOrderUseCase, sessionRepositoryPort,
                executorProvider != null && executorProvider.getIfAvailable() != null
                        ? executorProvider.getIfAvailable()
                        : Executors.newCachedThreadPool(r -> {
                            Thread t = new Thread(r, "webchat-sse-worker");
                            t.setDaemon(true);
                            return t;
                        }));
    }

    public WebChatController(ProcessMessageUseCase processMessageUseCase,
                             ManageOrderUseCase manageOrderUseCase,
                             ChatSessionRepositoryPort sessionRepositoryPort,
                             Executor streamExecutor) {
        this.processMessageUseCase = processMessageUseCase;
        this.manageOrderUseCase = manageOrderUseCase;
        this.sessionRepositoryPort = sessionRepositoryPort;
        this.streamExecutor = streamExecutor;
    }

    @PostMapping("/message")
    @Operation(summary = "Procesar mensaje del usuario en el widget web",
               description = "Recibe mensajes de texto o ubicaciones geográficas y retorna la respuesta del motor comercial")
    public ResponseEntity<ChatMessageResponse> sendMessage(
            @Parameter(description = "Identificador del comercio / tenant")
            @RequestHeader(value = "X-Tenant-ID", defaultValue = "tenant-hn-muebles") String tenantId,
            @Parameter(description = "Identificador persistente de la sesión del visitante")
            @RequestHeader(value = "X-Session-ID", required = false) String sessionId,
            @Valid @RequestBody ChatMessageRequest request,
            HttpServletRequest httpRequest) {

        String effectiveTenantId = (request.getTenantId() != null && !request.getTenantId().isBlank())
                ? request.getTenantId()
                : tenantId;

        String effectiveSessionId = (request.getSessionId() != null && !request.getSessionId().isBlank())
                ? request.getSessionId()
                : ((sessionId != null && !sessionId.isBlank()) ? sessionId : "web-session-" + UUID.randomUUID());

        GeoLocation location = null;
        if (request.getLocation() != null) {
            location = new GeoLocation(
                    request.getLocation().getLat(),
                    request.getLocation().getLng(),
                    request.getLocation().getAddress()
            );
        }

        String clientIp = extractClientIp(httpRequest);
        IncomingMessage incoming = new IncomingMessage(
                effectiveTenantId,
                Channel.WEB,
                effectiveSessionId,
                request.getMessage() != null ? request.getMessage() : "",
                location,
                clientIp
        );

        saveAttributionIfPresent(effectiveTenantId, effectiveSessionId, request.getAttribution());

        BotReply reply = processMessageUseCase.process(incoming);

        ChatMessageResponse response = mapToResponse(reply);
        return ResponseEntity.ok()
                .header("X-Session-ID", effectiveSessionId)
                .body(response);
    }

    @PostMapping(value = "/message/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Procesar mensaje del widget web con Streaming SSE",
               description = "Emite eventos status en tiempo real seguidos del evento response (ChatMessageResponse) y done")
    public SseEmitter sendMessageStream(
            @Parameter(description = "Identificador del comercio / tenant")
            @RequestHeader(value = "X-Tenant-ID", defaultValue = "tenant-hn-muebles") String tenantId,
            @Parameter(description = "Identificador persistente de la sesión del visitante")
            @RequestHeader(value = "X-Session-ID", required = false) String sessionId,
            @Valid @RequestBody ChatMessageRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {

        String effectiveTenantId = (request.getTenantId() != null && !request.getTenantId().isBlank())
                ? request.getTenantId()
                : tenantId;

        String effectiveSessionId = (request.getSessionId() != null && !request.getSessionId().isBlank())
                ? request.getSessionId()
                : ((sessionId != null && !sessionId.isBlank()) ? sessionId : "web-session-" + UUID.randomUUID());

        httpResponse.setHeader("X-Accel-Buffering", "no");
        httpResponse.setHeader("Cache-Control", "no-cache");
        httpResponse.setHeader("X-Session-ID", effectiveSessionId);

        GeoLocation location = null;
        if (request.getLocation() != null) {
            location = new GeoLocation(
                    request.getLocation().getLat(),
                    request.getLocation().getLng(),
                    request.getLocation().getAddress()
            );
        }

        String clientIp = extractClientIp(httpRequest);
        IncomingMessage incoming = new IncomingMessage(
                effectiveTenantId,
                Channel.WEB,
                effectiveSessionId,
                request.getMessage() != null ? request.getMessage() : "",
                location,
                clientIp
        );

        saveAttributionIfPresent(effectiveTenantId, effectiveSessionId, request.getAttribution());

        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        AtomicBoolean closed = new AtomicBoolean(false);
        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> {
            closed.set(true);
            emitter.complete();
        });
        emitter.onError(ex -> closed.set(true));

        TurnProgressPublisher progressPublisher = (stage, label) -> {
            if (!closed.get()) {
                sendSseEventSafely(emitter, closed, "status", Map.of(
                        "stage", stage != null ? stage : "analyzing",
                        "label", label != null ? label : "Procesando..."
                ));
            }
        };

        streamExecutor.execute(() -> {
            try {
                BotReply reply = TurnProgressPublisher.runWith(progressPublisher, () -> processMessageUseCase.process(incoming));
                ChatMessageResponse response = mapToResponse(reply);
                sendSseEventSafely(emitter, closed, "response", response);
                sendSseEventSafely(emitter, closed, "done", Map.of("status", "done"));
                if (!closed.get()) {
                    emitter.complete();
                }
            } catch (Exception ex) {
                log.warn("Error procesando stream SSE en /api/v1/chat/message/stream [tenant={}, session={}]: {}",
                        effectiveTenantId, effectiveSessionId, ex.getMessage());
                sendSseEventSafely(emitter, closed, "error", Map.of(
                        "message", "No pudimos procesar tu mensaje en este momento. Intenta nuevamente."
                ));
                sendSseEventSafely(emitter, closed, "done", Map.of("status", "error"));
                if (!closed.get()) {
                    emitter.complete();
                }
            }
        });

        return emitter;
    }

    private void sendSseEventSafely(SseEmitter emitter, AtomicBoolean closed, String eventName, Object data) {
        if (closed.get()) {
            return;
        }
        try {
            emitter.send(SseEmitter.event().name(eventName).data(data));
        } catch (Exception ex) {
            closed.set(true);
        }
    }

    @GetMapping("/tracking/{code}")
    @Operation(summary = "Rastrear pedido",
               description = "Consulta el estado y guía de un pedido por número SMAK-ORD-XXXX o código CAEX-XXXX")
    public ResponseEntity<OrderTrackingResponse> trackOrder(
            @RequestHeader(value = "X-Tenant-ID", defaultValue = "tenant-hn-muebles") String tenantId,
            @PathVariable("code") String code) {

        Optional<Order> orderOpt = manageOrderUseCase.findByNumberOrTracking(tenantId, code);
        return orderOpt.map(order -> ResponseEntity.ok(mapToTrackingResponse(order)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/reset")
    @Operation(summary = "Reiniciar sesión conversacional",
               description = "Limpia el estado y borrador de compra de la sesión actual")
    public ResponseEntity<Void> resetSession(
            @RequestHeader(value = "X-Tenant-ID", defaultValue = "tenant-hn-muebles") String tenantId,
            @RequestHeader("X-Session-ID") String sessionId,
            @RequestBody(required = false) ResetSessionRequest body) {

        String compositeId = tenantId + ":WEB:" + sessionId;
        sessionRepositoryPort.deleteById(compositeId);
        return ResponseEntity.noContent().build();
    }

    private ChatMessageResponse mapToResponse(BotReply reply) {
        ChatMessageResponse.ProductSummaryDto productDto = null;
        if (reply.product() != null) {
            Product p = reply.product();
            String img = (p.images() != null && !p.images().isEmpty()) ? p.images().get(0) : null;
            productDto = new ChatMessageResponse.ProductSummaryDto(
                    p.sku(),
                    p.name(),
                    p.salePrice(),
                    p.dimensions(),
                    p.colors(),
                    img
            );
        }

        ChatMessageResponse.OrderSummaryDto orderDto = null;
        if (reply.confirmedOrder() != null) {
            Order o = reply.confirmedOrder();
            orderDto = new ChatMessageResponse.OrderSummaryDto(
                    o.orderNumber(),
                    o.customerName(),
                    o.customerPhone(),
                    o.deliveryAddress(),
                    o.productSku(),
                    o.productName(),
                    o.quantity(),
                    o.total(),
                    o.status() != null ? o.status().name() : null,
                    o.trackingNumber(),
                    o.trackingCarrier()
            );
        }

        List<ChatMessageResponse.QuickButtonDto> buttonDtos = new java.util.ArrayList<>();
        if (reply.step() == com.smakbot.core.domain.model.CheckoutStep.CONFIRM) {
            buttonDtos.add(new ChatMessageResponse.QuickButtonDto("btn_confirm", "Confirmar pedido", "CONFIRM_ORDER"));
            buttonDtos.add(new ChatMessageResponse.QuickButtonDto("btn_modify", "Modificar datos", "MODIFY_ORDER"));
        }

        String firstImage = (reply.images() != null && !reply.images().isEmpty()) ? reply.images().get(0) : null;

        return new ChatMessageResponse(
                reply.text(),
                reply.step() != null ? reply.step().name() : null,
                firstImage,
                reply.images(),
                reply.videoUrl(),
                productDto,
                orderDto,
                buttonDtos
        );
    }

    private OrderTrackingResponse mapToTrackingResponse(Order order) {
        OrderTrackingResponse dto = new OrderTrackingResponse();
        dto.setOrderNumber(order.orderNumber());
        dto.setCustomerName(order.customerName());
        dto.setCustomerPhone(order.customerPhone());
        dto.setDeliveryAddress(order.deliveryAddress());
        dto.setProductSku(order.productSku());
        dto.setProductName(order.productName());
        dto.setQuantity(order.quantity());
        dto.setUnitPrice(order.unitPrice());
        dto.setTotal(order.total());
        dto.setStatus(order.status() != null ? order.status().name() : null);
        dto.setTrackingNumber(order.trackingNumber());
        dto.setTrackingCarrier(order.trackingCarrier());
        dto.setGpsMapUrl(order.gpsMapUrl());
        dto.setCancellationReason(order.cancellationReason());
        dto.setCancelledAt(order.cancelledAt() != null ? order.cancelledAt().toInstant() : null);
        dto.setCreatedAt(order.createdAt() != null ? order.createdAt().toInstant() : null);
        return dto;
    }

    private void saveAttributionIfPresent(String tenantId, String sessionId, ChatMessageRequest.AttributionPayload attr) {
        if (attributionRepository == null || attr == null || tenantId == null || sessionId == null) {
            return;
        }
        boolean hasAny = (attr.getUtmSource() != null && !attr.getUtmSource().isBlank())
                || (attr.getUtmCampaign() != null && !attr.getUtmCampaign().isBlank())
                || (attr.getFbclid() != null && !attr.getFbclid().isBlank())
                || (attr.getGclid() != null && !attr.getGclid().isBlank())
                || (attr.getLandingPage() != null && !attr.getLandingPage().isBlank());
        if (!hasAny) {
            return;
        }
        try {
            if (attributionRepository.findTopByTenantIdAndSessionIdOrderByCreatedAtDesc(tenantId, sessionId).isPresent()) {
                return;
            }
            MarketingAttributionEntity e = new MarketingAttributionEntity();
            e.setTenantId(tenantId);
            e.setSessionId(sessionId);
            e.setUtmSource(attr.getUtmSource());
            e.setUtmMedium(attr.getUtmMedium());
            e.setUtmCampaign(attr.getUtmCampaign());
            e.setUtmContent(attr.getUtmContent());
            e.setUtmTerm(attr.getUtmTerm());
            e.setLandingPage(attr.getLandingPage());
            e.setReferrer(attr.getReferrer());
            e.setFbclid(attr.getFbclid());
            e.setGclid(attr.getGclid());
            attributionRepository.save(e);
        } catch (Exception ex) {
            log.debug("No se pudo registrar atribución UTM para sesión {}: {}", sessionId, ex.getMessage());
        }
    }

    private String extractClientIp(HttpServletRequest req) {
        if (req == null) return null;
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        String realIp = req.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return req.getRemoteAddr();
    }
}
