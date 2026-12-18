package com.smakbot.core.infrastructure.adapter.in.web;

import com.smakbot.core.application.service.HandoffSseBroker;
import com.smakbot.core.application.service.HumanHandoffNotifierService;
import com.smakbot.core.domain.model.ChatSession;
import com.smakbot.core.domain.model.CheckoutStep;
import com.smakbot.core.domain.ports.out.ChatSessionRepositoryPort;
import com.smakbot.core.infrastructure.config.security.TenantSecurityContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/v1/admin/handoff")
@Tag(name = "Admin Handoff SSE", description = "Alertas en tiempo real de escalamiento humano y devolución de control al bot")
public class AdminHandoffSseController {

    private final HandoffSseBroker sseBroker;
    private final ChatSessionRepositoryPort sessionRepository;
    private final HumanHandoffNotifierService handoffNotifier;

    public AdminHandoffSseController(
            HandoffSseBroker sseBroker,
            ChatSessionRepositoryPort sessionRepository,
            HumanHandoffNotifierService handoffNotifier) {
        this.sseBroker = sseBroker;
        this.sessionRepository = sessionRepository;
        this.handoffNotifier = handoffNotifier;
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Stream SSE de alertas de handoff humano",
               description = "Emite eventos handoff_alert en tiempo real filtrados estrictamente por el tenant autorizado")
    public SseEmitter streamHandoffAlerts(
            @RequestHeader(value = "X-Tenant-ID", required = false) String requestedTenantId) {
        String authorizedTenantId = TenantSecurityContext.resolveAuthorizedTenantId(requestedTenantId);
        return sseBroker.register(authorizedTenantId);
    }

    @PostMapping("/{sessionId}/resume-bot")
    @Operation(summary = "Devolver control al bot",
               description = "Reactiva el bot para la sesión indicada y limpia la deduplicación de alerta en Redis")
    public ResponseEntity<Map<String, Object>> resumeBot(
            @RequestHeader(value = "X-Tenant-ID", required = false) String requestedTenantId,
            @PathVariable("sessionId") String rawSessionId) {
        String authorizedTenantId = TenantSecurityContext.resolveAuthorizedTenantId(requestedTenantId);
        String sessionId = URLDecoder.decode(rawSessionId, StandardCharsets.UTF_8);

        Optional<ChatSession> sessionOpt = sessionRepository.findById(sessionId);
        if (sessionOpt.isPresent()) {
            ChatSession session = sessionOpt.get();
            TenantSecurityContext.assertResourceBelongsToTenant(session.getTenantId(), authorizedTenantId);
            session.setStep(CheckoutStep.IDLE);
            session.setFallbackCount(0);
            sessionRepository.save(session);
        }

        handoffNotifier.clearHandoffNotification(authorizedTenantId, sessionId);

        return ResponseEntity.ok(Map.of(
                "status", "resumed",
                "tenantId", authorizedTenantId,
                "sessionId", sessionId
        ));
    }
}
