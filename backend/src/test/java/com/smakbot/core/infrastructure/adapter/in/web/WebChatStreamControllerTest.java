package com.smakbot.core.infrastructure.adapter.in.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.application.service.TurnProgressPublisher;
import com.smakbot.core.domain.model.BotReply;
import com.smakbot.core.domain.model.CheckoutStep;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.ports.in.ManageOrderUseCase;
import com.smakbot.core.domain.ports.in.ProcessMessageUseCase;
import com.smakbot.core.domain.ports.out.ChatSessionRepositoryPort;
import com.smakbot.core.infrastructure.config.security.ChatRateLimitFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebChatStreamControllerTest {

    @Test
    @DisplayName("POST /api/v1/chat/message/stream devuelve text/event-stream con eventos status, response y done")
    void testStreamEndpointEmitsStatusAndStructuredResponse() throws Exception {
        ProcessMessageUseCase processMessageUseCase = mock(ProcessMessageUseCase.class);
        ManageOrderUseCase manageOrderUseCase = mock(ManageOrderUseCase.class);
        ChatSessionRepositoryPort sessionRepo = mock(ChatSessionRepositoryPort.class);

        Product chair = new Product(
                UUID.randomUUID(), "smak", "ART0001",
                "Silla Gamer Smak - Giratoria 360º Reclinable", "Silla ergonómica",
                new BigDecimal("2499.00"), new BigDecimal("1899.00"), 10,
                "65x65x125 cm", "130 kg", "Negro", "Sillas Gamer",
                List.of("silla gamer"), List.of("https://cdn.example.com/chair.jpg"), true
        );

        when(processMessageUseCase.process(any())).thenAnswer(inv -> {
            TurnProgressPublisher.emit("analyzing", "Analizando tu consulta...");
            TurnProgressPublisher.emit("searching_catalog", "Consultando inventario y precios en tiempo real...");
            return BotReply.text("Tenemos la Silla Gamer Smak disponible a L.1,899 con envío gratis.")
                    .product(chair)
                    .images(List.of("https://cdn.example.com/chair.jpg"))
                    .build(CheckoutStep.NAME);
        });

        // Executor síncrono para determinismo en MockMvc
        WebChatController controller = new WebChatController(
                processMessageUseCase, manageOrderUseCase, sessionRepo, Runnable::run
        );
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        MvcResult mvcResult = mockMvc.perform(post("/api/v1/chat/message/stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tenant-ID", "smak")
                        .header("X-Session-ID", "sess-sse-1")
                        .content("{\"tenantId\":\"smak\",\"sessionId\":\"sess-sse-1\",\"message\":\"Precio de silla gamer\"}"))
                .andExpect(request().asyncStarted())
                .andReturn();

        MvcResult completed = mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Accel-Buffering", "no"))
                .andExpect(header().string("Cache-Control", "no-cache"))
                .andReturn();

        String contentType = completed.getResponse().getContentType();
        assertNotNull(contentType);
        assertTrue(contentType.contains("text/event-stream"), "Content-Type debe ser text/event-stream: " + contentType);

        String body = completed.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(body.contains("event:status"), "Debe emitir eventos status: " + body);
        assertTrue(body.contains("Consultando inventario y precios en tiempo real..."), "Debe emitir label de catálogo: " + body);
        assertTrue(body.contains("event:response"), "Debe emitir evento response: " + body);
        assertTrue(body.contains("Silla Gamer Smak"), "El evento response debe incluir el ChatMessageResponse completo: " + body);
        assertTrue(body.contains("event:done"), "Debe cerrar con evento done: " + body);
    }

    @Test
    @DisplayName("ChatRateLimitFilter devuelve 429 Too Many Requests en /api/v1/chat/message/stream al superar 20 req/min")
    void testRateLimitFilterBlocksStreamEndpointAfterThreshold() throws Exception {
        ChatRateLimitFilter filter = new ChatRateLimitFilter(
                null, new ObjectMapper(), false, 20, 15, 10, 60
        );

        for (int i = 1; i <= 20; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/chat/message/stream");
            req.setRemoteAddr("190.5.99.10");
            req.addHeader("X-Session-ID", "sess-stream-rl");
            req.setContent("{\"message\":\"hola\"}".getBytes(StandardCharsets.UTF_8));
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertEquals(200, res.getStatus(), "Petición SSE " + i + " debe pasar");
        }

        MockHttpServletRequest blocked = new MockHttpServletRequest("POST", "/api/v1/chat/message/stream");
        blocked.setRemoteAddr("190.5.99.10");
        blocked.addHeader("X-Session-ID", "sess-stream-rl");
        blocked.setContent("{\"message\":\"hola\"}".getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blocked, blockedRes, new MockFilterChain());

        assertEquals(429, blockedRes.getStatus());
        assertTrue(blockedRes.getContentAsString().contains("Demasiadas solicitudes"));
    }
}
