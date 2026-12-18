package com.smakbot.core.infrastructure.adapter.in.web;

import com.smakbot.core.domain.model.WhatsAppConfig;
import com.smakbot.core.domain.ports.out.NotificationSenderPort;
import com.smakbot.core.domain.ports.out.ProductVisionPort;
import com.smakbot.core.infrastructure.adapter.in.web.dto.WhatsAppWebhookPayload;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WhatsAppSenderBatchCoordinatorTest {

    private final WhatsAppConfig config = new WhatsAppConfig(
            "smak", "12345", "waba-1", "token", "verify", "secret"
    );

    @Test
    @DisplayName("Ráfaga concurrente (captura de chat + 'Eres una ia') se consolida en 1 solo turno sin pitch de producto")
    void testConcurrentScreenshotAndTextBurstConsolidatesIntoSingleTurn() throws Exception {
        NotificationSenderPort notifier = mock(NotificationSenderPort.class);
        ProductVisionPort vision = mock(ProductVisionPort.class);

        when(notifier.downloadMedia(eq(config), eq("media-chat-shot"))).thenReturn(new byte[]{1, 2, 3});
        when(vision.analyzeImage(any(), any(), any())).thenReturn(
                new ProductVisionPort.ProductVisionResult(
                        null, null, null, "Captura de pantalla de WhatsApp",
                        ProductVisionPort.ImageType.CHAT_SCREENSHOT
                )
        );

        WhatsAppWebhookPayload.Message shotMsg = new WhatsAppWebhookPayload.Message();
        shotMsg.setFrom("50499990001");
        shotMsg.setId("wamid-1");
        shotMsg.setType("image");
        WhatsAppWebhookPayload.WhatsAppImage img = new WhatsAppWebhookPayload.WhatsAppImage();
        img.setId("media-chat-shot");
        img.setMimeType("image/jpeg");
        shotMsg.setImage(img);

        WhatsAppWebhookPayload.Message textMsg = new WhatsAppWebhookPayload.Message();
        textMsg.setFrom("50499990001");
        textMsg.setId("wamid-2");
        textMsg.setType("text");
        WhatsAppWebhookPayload.Text txt = new WhatsAppWebhookPayload.Text();
        txt.setBody("Eres una ia");
        textMsg.setText(txt);

        List<WhatsAppWebhookPayload.Message> processed = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch firstFinished = new CountDownLatch(1);
        String senderKey = "smak:50499990001:" + System.nanoTime();

        Thread t1 = new Thread(() -> {
            WhatsAppSenderBatchCoordinator.submitAndRun(
                    senderKey, List.of(shotMsg), 350L, 1500L,
                    batch -> {
                        WhatsAppSenderBatchCoordinator.dispatchBatch(
                                config, new WhatsAppWebhookPayload.Value(), batch, notifier, vision, processed::add
                        );
                        firstFinished.countDown();
                    }
            );
        });

        Thread t2 = new Thread(() -> {
            try {
                Thread.sleep(100L);
            } catch (InterruptedException ignored) {
            }
            WhatsAppSenderBatchCoordinator.submitAndRun(
                    senderKey, List.of(textMsg), 350L, 1500L,
                    batch -> WhatsAppSenderBatchCoordinator.dispatchBatch(
                            config, new WhatsAppWebhookPayload.Value(), batch, notifier, vision, processed::add
                    )
            );
        });

        t1.start();
        t2.start();
        assertTrue(firstFinished.await(4, TimeUnit.SECONDS));
        t1.join(2000L);
        t2.join(2000L);

        assertEquals(1, processed.size(), "Solo debe disparar UN turno consolidado");
        assertEquals("text", processed.get(0).getType());
        assertEquals("Eres una ia", processed.get(0).getText().getBody());
        verify(notifier, never()).sendText(any(), any(), any());
    }

    @Test
    @DisplayName("Captura de chat aislada sin caption responde pidiendo aclaración en vez de iniciar pitch aleatorio")
    void testLoneChatScreenshotSendsFriendlyClarificationWithoutProductPitch() {
        NotificationSenderPort notifier = mock(NotificationSenderPort.class);
        ProductVisionPort vision = mock(ProductVisionPort.class);

        when(notifier.downloadMedia(eq(config), eq("media-lone-shot"))).thenReturn(new byte[]{5, 6, 7});
        when(vision.analyzeImage(any(), any(), any())).thenReturn(
                new ProductVisionPort.ProductVisionResult(
                        null, null, null, "Captura de conversación",
                        ProductVisionPort.ImageType.CHAT_SCREENSHOT
                )
        );

        WhatsAppWebhookPayload.Message shotMsg = new WhatsAppWebhookPayload.Message();
        shotMsg.setFrom("50499990002");
        shotMsg.setId("wamid-shot");
        shotMsg.setType("image");
        WhatsAppWebhookPayload.WhatsAppImage img = new WhatsAppWebhookPayload.WhatsAppImage();
        img.setId("media-lone-shot");
        shotMsg.setImage(img);

        List<WhatsAppWebhookPayload.Message> processed = new ArrayList<>();
        WhatsAppSenderBatchCoordinator.dispatchBatch(
                config, new WhatsAppWebhookPayload.Value(), List.of(shotMsg), notifier, vision, processed::add
        );

        assertTrue(processed.isEmpty(), "No debe inyectar 'Hola, me interesa este producto' al motor comercial");
        verify(notifier, times(1)).sendText(eq(config), eq("50499990002"), contains("Recibí tu captura"));
    }

    @Test
    @DisplayName("Dos mensajes rápidos de texto ('Hola' + 'entregas con forza?') se combinan en 1 solo turno")
    void testTwoQuickTextMessagesMergeIntoSingleTurn() {
        NotificationSenderPort notifier = mock(NotificationSenderPort.class);
        ProductVisionPort vision = mock(ProductVisionPort.class);

        WhatsAppWebhookPayload.Message m1 = new WhatsAppWebhookPayload.Message();
        m1.setFrom("50499990003");
        m1.setId("w1");
        m1.setType("text");
        WhatsAppWebhookPayload.Text t1 = new WhatsAppWebhookPayload.Text();
        t1.setBody("Hola");
        m1.setText(t1);

        WhatsAppWebhookPayload.Message m2 = new WhatsAppWebhookPayload.Message();
        m2.setFrom("50499990003");
        m2.setId("w2");
        m2.setType("text");
        WhatsAppWebhookPayload.Text t2 = new WhatsAppWebhookPayload.Text();
        t2.setBody("entregas con forza?");
        m2.setText(t2);

        List<WhatsAppWebhookPayload.Message> processed = new ArrayList<>();
        WhatsAppSenderBatchCoordinator.dispatchBatch(
                config, new WhatsAppWebhookPayload.Value(), List.of(m1, m2), notifier, vision, processed::add
        );

        assertEquals(1, processed.size());
        assertEquals("Hola\nentregas con forza?", processed.get(0).getText().getBody());
    }
}
