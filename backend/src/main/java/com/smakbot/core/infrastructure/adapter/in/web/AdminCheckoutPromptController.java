package com.smakbot.core.infrastructure.adapter.in.web;

import com.smakbot.core.application.service.CheckoutPromptService;
import com.smakbot.core.infrastructure.config.security.TenantSecurityContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/checkout-prompts")
@Tag(name = "Admin - Flujo de Compra", description = "Configuración editable de los mensajes que envía el bot durante el proceso de compra")
public class AdminCheckoutPromptController {

    private final CheckoutPromptService promptService;

    public AdminCheckoutPromptController(CheckoutPromptService promptService) {
        this.promptService = promptService;
    }

    @GetMapping
    @Operation(summary = "Listar pasos configurables del flujo de compra")
    public ResponseEntity<List<CheckoutPromptService.CheckoutPromptView>> list(
            @RequestHeader(value = "X-Tenant-ID", required = false) String headerTenantId,
            @RequestParam(required = false) String tenantId) {
        String resolvedTenant = TenantSecurityContext.resolveAuthorizedTenantId(
                headerTenantId != null && !headerTenantId.isBlank() ? headerTenantId : tenantId);
        return ResponseEntity.ok(promptService.listForTenant(resolvedTenant));
    }

    @PutMapping("/{stepKey}")
    @Operation(summary = "Actualizar el texto de un paso del flujo de compra")
    public ResponseEntity<CheckoutPromptService.CheckoutPromptView> update(
            @PathVariable String stepKey,
            @RequestHeader(value = "X-Tenant-ID", required = false) String headerTenantId,
            @RequestParam(required = false) String tenantId,
            @RequestBody Map<String, String> body) {
        String resolvedTenant = TenantSecurityContext.resolveAuthorizedTenantId(
                headerTenantId != null && !headerTenantId.isBlank() ? headerTenantId : tenantId);
        String promptText = body != null ? body.get("promptText") : null;
        return ResponseEntity.ok(promptService.savePrompt(resolvedTenant, stepKey, promptText));
    }

    @PostMapping("/{stepKey}/reset")
    @Operation(summary = "Restaurar el texto predeterminado de un paso del flujo de compra")
    public ResponseEntity<CheckoutPromptService.CheckoutPromptView> reset(
            @PathVariable String stepKey,
            @RequestHeader(value = "X-Tenant-ID", required = false) String headerTenantId,
            @RequestParam(required = false) String tenantId) {
        String resolvedTenant = TenantSecurityContext.resolveAuthorizedTenantId(
                headerTenantId != null && !headerTenantId.isBlank() ? headerTenantId : tenantId);
        return ResponseEntity.ok(promptService.resetPrompt(resolvedTenant, stepKey));
    }
}
