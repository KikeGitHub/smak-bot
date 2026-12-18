package com.smakbot.core.infrastructure.adapter.out.openai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.application.service.ai.tools.SalesAssistantTools;
import com.smakbot.core.domain.model.Channel;
import com.smakbot.core.domain.model.ChatSession;
import com.smakbot.core.domain.model.CheckoutStep;
import com.smakbot.core.domain.model.IncomingMessage;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.AiSalesAssistantPort.AssistantDecision;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpenAiSalesAssistantAdapterToolLoopTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Corta bucle de tool_calls en MAX_TOOL_ITERATIONS = 3 omitiendo 'tools' en la 4ta llamada sin colgarse")
    void testToolCallsLoopStopsAtMaxIterations() throws Exception {
        SalesAssistantTools tools = mock(SalesAssistantTools.class);
        when(tools.searchCatalog(anyString(), anyString(), anyString()))
                .thenReturn(Map.of("totalReturned", 0, "products", List.of()));

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        List<JsonNode> requests = new ArrayList<>();
        AtomicInteger callCount = new AtomicInteger(0);

        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            JsonNode req = objectMapper.readTree(exchange.getRequestBody().readAllBytes());
            requests.add(req);
            int n = callCount.incrementAndGet();

            String respJson;
            if (req.has("tools")) {
                // Simula un modelo insistiendo en llamar herramientas en cada iteración permitida
                respJson = """
                        {
                          "id": "chatcmpl-loop-%d",
                          "choices": [{
                            "index": 0,
                            "message": {
                              "role": "assistant",
                              "content": null,
                              "tool_calls": [{
                                "id": "call_%d",
                                "type": "function",
                                "function": {
                                  "name": "search_catalog",
                                  "arguments": "{\\"query\\":\\"silla\\",\\"category\\":\\"\\"}"
                                }
                              }]
                            },
                            "finish_reason": "tool_calls"
                          }],
                          "usage": { "prompt_tokens": 50, "completion_tokens": 10, "total_tokens": 60 }
                        }
                        """.formatted(n, n);
            } else {
                // En la 4ta llamada (tras 3 iteraciones de tools), no recibe 'tools' y devuelve respuesta final JSON
                respJson = """
                        {
                          "id": "chatcmpl-final",
                          "choices": [{
                            "index": 0,
                            "message": {
                              "role": "assistant",
                              "content": "{\\"messageIntent\\":\\"FAQ_QUESTION\\",\\"replyText\\":\\"Por el momento no encontré ese modelo exacto. ¿Te gustaría ver nuestras sillas disponibles?\\",\\"nextStep\\":\\"IDLE\\",\\"selectedSku\\":null,\\"sendProductPhotos\\":false,\\"sendAllPhotos\\":false,\\"cancelCheckout\\":false,\\"confirmOrderNow\\":false,\\"draft\\":{\\"productSku\\":null,\\"quantity\\":null,\\"customerName\\":null,\\"deliveryAddress\\":null,\\"agencyPickup\\":null,\\"customerPhone\\":null,\\"requiresInvoice\\":null,\\"rtn\\":null,\\"businessName\\":null}}"
                            },
                            "finish_reason": "stop"
                          }],
                          "usage": { "prompt_tokens": 80, "completion_tokens": 20, "total_tokens": 100 }
                        }
                        """;
            }

            byte[] bytes = respJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            OpenAiSalesAssistantAdapter adapter = new OpenAiSalesAssistantAdapter(
                    "sk-test-loop-key", "gpt-4.1-mini", baseUrl, objectMapper, tools, meterRegistry
            );

            Tenant tenant = new Tenant("smak", "SMAK Muebles", "HN", "L.", "+504 3306-2631", true);
            ChatSession session = new ChatSession("smak:WEB:loop-test", "smak", Channel.WEB);

            AssistantDecision decision = adapter.generateReply(
                    tenant, List.of(), List.of(), List.of(), List.of(), session,
                    new IncomingMessage("smak", Channel.WEB, "loop-test", "tienen silla galáctica?", null)
            );

            assertEquals(4, requests.size(), "Debe hacer exactamente 3 iteraciones con tools + 1 llamada final sin tools");
            assertTrue(requests.get(0).has("tools"));
            assertTrue(requests.get(1).has("tools"));
            assertTrue(requests.get(2).has("tools"));
            assertFalse(requests.get(3).has("tools"), "La 4ta llamada debe omitir 'tools' para cortar cualquier bucle infinito");

            assertEquals(CheckoutStep.IDLE, decision.nextStep());
            assertTrue(decision.replyText().contains("sillas disponibles"));
            assertEquals(280.0, meterRegistry.get("smakbot.ai.tokens")
                    .tag("tenantId", "smak").tag("model", "gpt-4.1-mini").tag("type", "total").counter().count());
        } finally {
            server.stop(0);
        }
    }
}
