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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WhatsAppWebhookSecurityTest {

    private WhatsAppConfigRepositoryPort configRepo;
    private ProcessMessageUseCase processMessageUseCase;
    private NotificationSenderPort notificationSenderPort;
    private AudioTranscriptionPort audioTranscriptionPort;
    private TextToSpeechPort textToSpeechPort;
    private ProductVisionPort productVisionPort;
    private WhatsAppIdempotencyService idempotencyService;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        configRepo = mock(WhatsAppConfigRepositoryPort.class);
        processMessageUseCase = mock(ProcessMessageUseCase.class);
        notificationSenderPort = mock(NotificationSenderPort.class);
        audioTranscriptionPort = mock(AudioTranscriptionPort.class);
        textToSpeechPort = mock(TextToSpeechPort.class);
        productVisionPort = mock(ProductVisionPort.class);
        idempotencyService = mock(WhatsAppIdempotencyService.class);
        objectMapper = new ObjectMapper();
    }

    private WhatsAppWebhookController createController(String envVerifyToken, String envAppSecret) {
        return new WhatsAppWebhookController(
                configRepo,
                processMessageUseCase,
                notificationSenderPort,
                audioTranscriptionPort,
                textToSpeechPort,
                productVisionPort,
                idempotencyService,
                objectMapper,
                "",
                "es",
                envVerifyToken,
                envAppSecret
        );
    }

    private static String sign(String payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        return "sha256=" + HexFormat.of().formatHex(digest);
    }

    @Test
    @DisplayName("POST webhook rechaza 401 sin firma o con firma HMAC inválida")
    void testRejectsMissingOrInvalidSignature() {
        String phoneId = "1365030800034289";
        when(configRepo.findByPhoneNumberId(phoneId)).thenReturn(Optional.of(
                new WhatsAppConfig("smak", phoneId, "waba", "tok", "vt", "super-meta-app-secret")
        ));
        WhatsAppWebhookController controller = createController("", "");
        String body = "{\"entry\":[{\"changes\":[{\"value\":{\"metadata\":{\"phone_number_id\":\"" + phoneId + "\"}}}]}]}";

        ResponseEntity<String> missingSig = controller.receiveWebhook(body, null);
        assertEquals(HttpStatus.UNAUTHORIZED, missingSig.getStatusCode());

        ResponseEntity<String> badSig = controller.receiveWebhook(body, "sha256=deadbeef");
        assertEquals(HttpStatus.UNAUTHORIZED, badSig.getStatusCode());

        verifyNoInteractions(processMessageUseCase);
    }

    @Test
    @DisplayName("POST webhook rechaza 401 cuando appSecret no está configurado ni en BD ni en propiedades")
    void testRejectsWhenAppSecretAbsent() throws Exception {
        String phoneId = "1365030800034289";
        when(configRepo.findByPhoneNumberId(phoneId)).thenReturn(Optional.of(
                new WhatsAppConfig("smak", phoneId, "waba", "tok", "vt", null)
        ));
        WhatsAppWebhookController controller = createController("", "");
        String body = "{\"entry\":[{\"changes\":[{\"value\":{\"metadata\":{\"phone_number_id\":\"" + phoneId + "\"}}}]}]}";

        ResponseEntity<String> res = controller.receiveWebhook(body, sign(body, "any-secret"));
        assertEquals(HttpStatus.UNAUTHORIZED, res.getStatusCode());
        verifyNoInteractions(processMessageUseCase);
    }

    @Test
    @DisplayName("POST webhook acepta 200 EVENT_RECEIVED cuando firma X-Hub-Signature-256 es válida")
    void testAcceptsValidSignature() throws Exception {
        String phoneId = "1365030800034289";
        String secret = "meta-prod-secret-xyz";
        when(configRepo.findByPhoneNumberId(phoneId)).thenReturn(Optional.of(
                new WhatsAppConfig("smak", phoneId, "waba", "tok", "vt", secret)
        ));
        WhatsAppWebhookController controller = createController("", "");
        String body = "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":[{\"value\":{\"metadata\":{\"phone_number_id\":\"" + phoneId + "\"}}}]}]}";

        ResponseEntity<String> res = controller.receiveWebhook(body, sign(body, secret));
        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertEquals("EVENT_RECEIVED", res.getBody());
    }

    @Test
    @DisplayName("GET verifyWebhook NO acepta tokens hardcoded si no existen en BD ni entorno")
    void testVerifyWebhookRejectsLegacyHardcodedTokensUnlessConfigured() {
        when(configRepo.findByVerifyToken(any())).thenReturn(Optional.empty());
        WhatsAppWebhookController controller = createController("", "");

        assertEquals(HttpStatus.FORBIDDEN, controller.verifyWebhook("subscribe", "smakbot_secret_token_2026", "ch1").getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, controller.verifyWebhook("subscribe", "smakbot-verify-dev", "ch2").getStatusCode());

        when(configRepo.findByVerifyToken("db-secret-token")).thenReturn(Optional.of(
                new WhatsAppConfig("smak", "123", "waba", "tok", "db-secret-token", "sec")
        ));
        ResponseEntity<String> okDb = controller.verifyWebhook("subscribe", "db-secret-token", "challenge-ok");
        assertEquals(HttpStatus.OK, okDb.getStatusCode());
        assertEquals("challenge-ok", okDb.getBody());

        WhatsAppWebhookController envController = createController("env-secret-token", "");
        ResponseEntity<String> okEnv = envController.verifyWebhook("subscribe", "env-secret-token", "challenge-env");
        assertEquals(HttpStatus.OK, okEnv.getStatusCode());
        assertEquals("challenge-env", okEnv.getBody());
    }
}
