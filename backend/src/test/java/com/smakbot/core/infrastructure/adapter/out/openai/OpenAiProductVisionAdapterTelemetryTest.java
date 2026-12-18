package com.smakbot.core.infrastructure.adapter.out.openai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.domain.ports.out.ProductVisionPort;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class OpenAiProductVisionAdapterTelemetryTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("OpenAiProductVisionAdapter extrae usage y registra tokens, latencia y errores etiquetados con tenantId real")
    void testVisionTelemetryRecordsTokensLatencyAndErrorsByTenant() throws Exception {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        AtomicInteger callSeq = new AtomicInteger(0);

        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            int n = callSeq.incrementAndGet();
            if (n == 1) {
                String okResp = """
                        {
                          "id": "chatcmpl-vis-1",
                          "choices": [{
                            "index": 0,
                            "message": {
                              "role": "assistant",
                              "content": "{\\"imageType\\":\\"PRODUCT\\",\\"sku\\":\\"ART0001\\",\\"productName\\":\\"Silla Gamer Smak\\",\\"detectedPrice\\":1899.0,\\"summary\\":\\"Silla gamer negra\\"}"
                            }
                          }],
                          "usage": { "prompt_tokens": 180, "completion_tokens": 45, "total_tokens": 225 }
                        }
                        """;
                byte[] bytes = okResp.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            } else {
                byte[] err = "{\"error\":\"upstream timeout\"}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(500, err.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(err);
                }
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            OpenAiProductVisionAdapter adapter = new OpenAiProductVisionAdapter(
                    "sk-test-vision-key", "gpt-4.1-mini", baseUrl, objectMapper, meterRegistry
            );

            byte[] dummyImage = new byte[]{1, 2, 3, 4};

            // 1. Llamada exitosa con tenantId real = "smak"
            ProductVisionPort.ProductVisionResult res = adapter.analyzeImage("smak", dummyImage, "image/jpeg", "info");
            assertEquals("ART0001", res.sku());
            assertEquals("Silla Gamer Smak", res.productName());
            assertEquals(ProductVisionPort.ImageType.PRODUCT, res.imageType());

            assertEquals(180.0, meterRegistry.get("smakbot.ai.tokens")
                    .tag("tenantId", "smak").tag("model", "gpt-4.1-mini").tag("type", "prompt").counter().count());
            assertEquals(45.0, meterRegistry.get("smakbot.ai.tokens")
                    .tag("tenantId", "smak").tag("model", "gpt-4.1-mini").tag("type", "completion").counter().count());
            assertEquals(225.0, meterRegistry.get("smakbot.ai.tokens")
                    .tag("tenantId", "smak").tag("model", "gpt-4.1-mini").tag("type", "total").counter().count());
            assertEquals(1L, meterRegistry.get("smakbot.ai.latency")
                    .tag("tenantId", "smak").tag("model", "gpt-4.1-mini").tag("operation", "vision").timer().count());

            // 2. Llamada con error 500 -> incrementa smakbot.ai.errors para tenant "tenant-b"
            ProductVisionPort.ProductVisionResult errRes = adapter.analyzeImage("tenant-b", dummyImage, "image/jpeg", "foto");
            assertNull(errRes.sku());
            assertEquals(1.0, meterRegistry.get("smakbot.ai.errors")
                    .tag("tenantId", "tenant-b").tag("model", "gpt-4.1-mini").tag("operation", "vision").counter().count());
        } finally {
            server.stop(0);
        }
    }
}
