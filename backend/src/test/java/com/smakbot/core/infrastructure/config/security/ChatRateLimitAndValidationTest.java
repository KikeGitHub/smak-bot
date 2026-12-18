package com.smakbot.core.infrastructure.config.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.domain.model.BotReply;
import com.smakbot.core.domain.model.CheckoutStep;
import com.smakbot.core.domain.ports.in.ManageOrderUseCase;
import com.smakbot.core.domain.ports.in.ProcessMessageUseCase;
import com.smakbot.core.domain.ports.out.ChatSessionRepositoryPort;
import com.smakbot.core.infrastructure.adapter.in.web.GlobalExceptionHandler;
import com.smakbot.core.infrastructure.adapter.in.web.WebChatController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ChatRateLimitAndValidationTest {

    private MockMvc mockMvc;
    private ProcessMessageUseCase processMessageUseCase;
    private ManageOrderUseCase manageOrderUseCase;

    @BeforeEach
    void setUp() {
        processMessageUseCase = mock(ProcessMessageUseCase.class);
        manageOrderUseCase = mock(ManageOrderUseCase.class);
        ChatSessionRepositoryPort sessionRepo = mock(ChatSessionRepositoryPort.class);

        when(processMessageUseCase.process(any()))
                .thenReturn(BotReply.text("Hola, ¿en qué puedo ayudarte?").build(CheckoutStep.IDLE));
        when(manageOrderUseCase.findByNumberOrTracking(any(), any()))
                .thenReturn(Optional.empty());

        WebChatController controller = new WebChatController(processMessageUseCase, manageOrderUseCase, sessionRepo);
        ChatRateLimitFilter filter = new ChatRateLimitFilter(null, new ObjectMapper(), false, 20, 15, 60);

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(filter)
                .build();
    }

    @Test
    @DisplayName("POST /api/v1/chat/message rechaza 400 Bad Request si el mensaje está vacío o supera 600 caracteres")
    void testChatMessageValidation() throws Exception {
        mockMvc.perform(post("/api/v1/chat/message")
                        .header("X-Tenant-ID", "smak")
                        .header("X-Session-ID", "val-sess-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString("vacío")));

        String overLimit = "a".repeat(601);
        mockMvc.perform(post("/api/v1/chat/message")
                        .header("X-Tenant-ID", "smak")
                        .header("X-Session-ID", "val-sess-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"" + overLimit + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString("600")));
    }

    @Test
    @DisplayName("POST /api/v1/chat/message aplica rate-limit 20 req/min por IP+sessionId (leyendo sessionId del body)")
    void testChatMessageRateLimit() throws Exception {
        String body = "{\"tenantId\":\"smak\",\"sessionId\":\"burst-sess\",\"message\":\"hola\"}";

        for (int i = 0; i < 20; i++) {
            mockMvc.perform(post("/api/v1/chat/message")
                            .header("X-Tenant-ID", "smak")
                            .with(req -> { req.setRemoteAddr("203.0.113.10"); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.text").value("Hola, ¿en qué puedo ayudarte?"));
        }

        // Petición #21 para la misma IP + sessionId -> 429 Too Many Requests
        mockMvc.perform(post("/api/v1/chat/message")
                        .header("X-Tenant-ID", "smak")
                        .with(req -> { req.setRemoteAddr("203.0.113.10"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error").value("Demasiadas solicitudes. Intenta de nuevo en un minuto."));

        // Otra sessionId en la misma IP no comparte bucket
        mockMvc.perform(post("/api/v1/chat/message")
                        .header("X-Tenant-ID", "smak")
                        .with(req -> { req.setRemoteAddr("203.0.113.10"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenantId\":\"smak\",\"sessionId\":\"other-sess\",\"message\":\"hola\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /api/v1/chat/tracking/** aplica rate-limit 15 req/min por IP")
    void testTrackingRateLimit() throws Exception {
        for (int i = 0; i < 15; i++) {
            mockMvc.perform(get("/api/v1/chat/tracking/SMAK-ORD-1001")
                            .header("X-Tenant-ID", "smak")
                            .with(req -> { req.setRemoteAddr("198.51.100.77"); return req; }))
                    .andExpect(status().isNotFound());
        }

        mockMvc.perform(get("/api/v1/chat/tracking/SMAK-ORD-1001")
                        .header("X-Tenant-ID", "smak")
                        .with(req -> { req.setRemoteAddr("198.51.100.77"); return req; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error").value("Demasiadas solicitudes. Intenta de nuevo en un minuto."));
    }
}
