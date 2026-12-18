package com.smakbot.core.infrastructure.adapter.in.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.domain.model.WhatsAppConfig;
import com.smakbot.core.domain.ports.in.ProcessMessageUseCase;
import com.smakbot.core.domain.ports.out.AudioTranscriptionPort;
import com.smakbot.core.domain.ports.out.NotificationSenderPort;
import com.smakbot.core.domain.ports.out.ProductVisionPort;
import com.smakbot.core.domain.ports.out.TextToSpeechPort;
import com.smakbot.core.domain.ports.out.WhatsAppConfigRepositoryPort;
import com.smakbot.core.infrastructure.service.redis.WhatsAppIdempotencyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WhatsAppWebhookControllerSecurityTest {

    private WhatsAppConfigRepositoryPort configRepo;
    private MockMvc mockMvc;

    private static final String SAMPLE_PAYLOAD = """
            {
              "object": "whatsapp_business_account",
              "entry": [{
                "id": "waba-1",
                "changes": [{
                  "field": "messages",
                  "value": {
                    "metadata": { "phone_number_id": "10987654321" },
                    "messages": []
                  }
                }]
              }]
            }
            """;

    @BeforeEach
    void setUp() {
        configRepo = mock(WhatsAppConfigRepositoryPort.class);
        WhatsAppWebhookController controller = new WhatsAppWebhookController(
                configRepo,
                mock(ProcessMessageUseCase.class),
                mock(NotificationSenderPort.class),
                mock(AudioTranscriptionPort.class),
                mock(TextToSpeechPort.class),
                mock(ProductVisionPort.class),
                mock(WhatsAppIdempotencyService.class),
                new ObjectMapper(),
                "",
                "es",
                "",
                ""
        );
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("POST /api/v1/whatsapp/webhook devuelve 200 OK con firma X-Hub-Signature-256 válida")
    void testValidHmacSignatureReturns200() throws Exception {
        String appSecret = "super_secret_meta_key_2026";
        WhatsAppConfig cfg = new WhatsAppConfig(
                "tenant-a", "10987654321", "waba-1", "token", "verify", appSecret
        );
        when(configRepo.findByPhoneNumberId("10987654321")).thenReturn(Optional.of(cfg));

        String validSig = computeHmacSha256(SAMPLE_PAYLOAD, appSecret);

        mockMvc.perform(post("/api/v1/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", validSig)
                        .content(SAMPLE_PAYLOAD))
                .andExpect(status().isOk())
                .andExpect(content().string("EVENT_RECEIVED"));
    }

    @Test
    @DisplayName("POST /api/v1/whatsapp/webhook devuelve 401 Unauthorized cuando la firma está alterada")
    void testTamperedSignatureReturns401() throws Exception {
        String appSecret = "super_secret_meta_key_2026";
        WhatsAppConfig cfg = new WhatsAppConfig(
                "tenant-a", "10987654321", "waba-1", "token", "verify", appSecret
        );
        when(configRepo.findByPhoneNumberId("10987654321")).thenReturn(Optional.of(cfg));

        mockMvc.perform(post("/api/v1/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", "sha256=0000000000000000000000000000000000000000000000000000000000000000")
                        .content(SAMPLE_PAYLOAD))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /api/v1/whatsapp/webhook devuelve 401 Unauthorized cuando falta appSecret y NO usa fallback 'smak'")
    void testMissingAppSecretReturns401WithoutSmakFallback() throws Exception {
        when(configRepo.findByPhoneNumberId("10987654321")).thenReturn(Optional.empty());

        String sig = computeHmacSha256(SAMPLE_PAYLOAD, "smak_secret");

        mockMvc.perform(post("/api/v1/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", sig)
                        .content(SAMPLE_PAYLOAD))
                .andExpect(status().isUnauthorized());

        verify(configRepo, never()).findByTenantId(anyString());
    }

    private static String computeHmacSha256(String payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        return "sha256=" + HexFormat.of().formatHex(digest);
    }
}
