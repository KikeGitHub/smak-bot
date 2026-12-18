package com.smakbot.core.infrastructure.adapter.in.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smakbot.core.domain.model.WhatsAppConfig;
import com.smakbot.core.domain.ports.out.NotificationSenderPort;
import com.smakbot.core.domain.ports.out.ProductVisionPort;
import com.smakbot.core.infrastructure.adapter.in.web.dto.WhatsAppWebhookPayload;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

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
        when(vision.analyzeImage(any(), any(), any(), any())).thenReturn(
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
        when(vision.analyzeImage(any(), any(), any(), any())).thenReturn(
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

    @Test
    @DisplayName("Redis distribuido: 3 mensajes consecutivos dentro de la ventana se consolidan en 1 solo turno en orden")
    void testRedisDebounceConsolidatesThreeConsecutiveMessagesInOrder() throws Exception {
        StringRedisTemplate fakeRedis = createInMemoryRedisTemplate();
        WhatsAppSenderBatchCoordinator coordinator = new WhatsAppSenderBatchCoordinator(
                fakeRedis, new ObjectMapper(), true, 300L, 2000L
        );

        NotificationSenderPort notifier = mock(NotificationSenderPort.class);
        ProductVisionPort vision = mock(ProductVisionPort.class);
        List<WhatsAppWebhookPayload.Message> processed = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch done = new CountDownLatch(1);
        String senderKey = "smak:50499880011";

        WhatsAppWebhookPayload.Message m1 = textMessage("50499880011", "w1", "Hola");
        WhatsAppWebhookPayload.Message m2 = textMessage("50499880011", "w2", "tienen la silla gamer");
        WhatsAppWebhookPayload.Message m3 = textMessage("50499880011", "w3", "cuanto vale");

        Thread t1 = new Thread(() -> coordinator.submit(senderKey, List.of(m1), batch -> {
            WhatsAppSenderBatchCoordinator.dispatchBatch(config, new WhatsAppWebhookPayload.Value(), batch, notifier, vision, processed::add);
            done.countDown();
        }));
        Thread t2 = new Thread(() -> {
            sleepQuietly(70L);
            coordinator.submit(senderKey, List.of(m2), batch -> {
                WhatsAppSenderBatchCoordinator.dispatchBatch(config, new WhatsAppWebhookPayload.Value(), batch, notifier, vision, processed::add);
                done.countDown();
            });
        });
        Thread t3 = new Thread(() -> {
            sleepQuietly(140L);
            coordinator.submit(senderKey, List.of(m3), batch -> {
                WhatsAppSenderBatchCoordinator.dispatchBatch(config, new WhatsAppWebhookPayload.Value(), batch, notifier, vision, processed::add);
                done.countDown();
            });
        });

        t1.start();
        t2.start();
        t3.start();

        assertTrue(done.await(4, TimeUnit.SECONDS), "Debe completar el turno consolidado");
        t1.join(2000L);
        t2.join(2000L);
        t3.join(2000L);

        assertEquals(1, processed.size(), "Los 3 mensajes deben consolidarse en exactamente 1 ejecución");
        assertEquals("Hola\ntienen la silla gamer\ncuanto vale", processed.get(0).getText().getBody());
    }

    @Test
    @DisplayName("Exclusión mutua distribuida: 2 instancias compitiendo sobre Redis producen 1 sola respuesta sin duplicados")
    void testDistributedMutualExclusionAcrossTwoInstancesNoDuplicates() throws Exception {
        StringRedisTemplate sharedRedis = createInMemoryRedisTemplate();
        WhatsAppSenderBatchCoordinator instanceA = new WhatsAppSenderBatchCoordinator(
                sharedRedis, new ObjectMapper(), true, 250L, 2000L
        );
        WhatsAppSenderBatchCoordinator instanceB = new WhatsAppSenderBatchCoordinator(
                sharedRedis, new ObjectMapper(), true, 250L, 2000L
        );

        NotificationSenderPort notifier = mock(NotificationSenderPort.class);
        ProductVisionPort vision = mock(ProductVisionPort.class);
        AtomicInteger handlerCalls = new AtomicInteger(0);
        List<WhatsAppWebhookPayload.Message> processed = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch finished = new CountDownLatch(1);
        String senderKey = "smak:50499880022";

        WhatsAppWebhookPayload.Message msgA = textMessage("50499880022", "wa-a", "Hola buenas");
        WhatsAppWebhookPayload.Message msgB = textMessage("50499880022", "wa-b", "quiero precio de escritorio");

        Thread nodeA = new Thread(() -> instanceA.submit(senderKey, List.of(msgA), batch -> {
            handlerCalls.incrementAndGet();
            WhatsAppSenderBatchCoordinator.dispatchBatch(config, new WhatsAppWebhookPayload.Value(), batch, notifier, vision, processed::add);
            finished.countDown();
        }));
        Thread nodeB = new Thread(() -> {
            sleepQuietly(40L);
            instanceB.submit(senderKey, List.of(msgB), batch -> {
                handlerCalls.incrementAndGet();
                WhatsAppSenderBatchCoordinator.dispatchBatch(config, new WhatsAppWebhookPayload.Value(), batch, notifier, vision, processed::add);
                finished.countDown();
            });
        });

        nodeA.start();
        nodeB.start();
        assertTrue(finished.await(4, TimeUnit.SECONDS));
        nodeA.join(2000L);
        nodeB.join(2000L);

        assertEquals(1, handlerCalls.get(), "Solo una instancia debe ejecutar el batchHandler");
        assertEquals(1, processed.size(), "No deben generarse respuestas duplicadas");
        assertTrue(processed.get(0).getText().getBody().contains("Hola buenas"));
        assertTrue(processed.get(0).getText().getBody().contains("quiero precio de escritorio"));
    }

    @Test
    @DisplayName("Fallback resiliente: si Redis falla al encolar, degrada a memoria local sin perder el mensaje")
    void testRedisFailureFallsBackCleanlyToLocalMemory() {
        StringRedisTemplate brokenRedis = mock(StringRedisTemplate.class);
        when(brokenRedis.opsForList()).thenThrow(new RedisConnectionFailureException("Connection refused"));

        WhatsAppSenderBatchCoordinator coordinator = new WhatsAppSenderBatchCoordinator(
                brokenRedis, new ObjectMapper(), true, 120L, 1000L
        );

        List<List<WhatsAppWebhookPayload.Message>> batches = Collections.synchronizedList(new ArrayList<>());
        WhatsAppWebhookPayload.Message msg = textMessage("50499880033", "w-fb", "Tienen envíos a La Ceiba?");

        assertDoesNotThrow(() -> coordinator.submit("smak:50499880033", List.of(msg), batches::add));
        assertEquals(1, batches.size(), "Debe procesar el mensaje mediante fallback en memoria local");
        assertEquals("Tienen envíos a La Ceiba?", batches.get(0).get(0).getText().getBody());
    }

    private static WhatsAppWebhookPayload.Message textMessage(String from, String id, String body) {
        WhatsAppWebhookPayload.Message m = new WhatsAppWebhookPayload.Message();
        m.setFrom(from);
        m.setId(id);
        m.setType("text");
        WhatsAppWebhookPayload.Text t = new WhatsAppWebhookPayload.Text();
        t.setBody(body);
        m.setText(t);
        return m;
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    @SuppressWarnings("unchecked")
    private static StringRedisTemplate createInMemoryRedisTemplate() {
        Map<String, String> values = new ConcurrentHashMap<>();
        Map<String, List<String>> lists = new ConcurrentHashMap<>();
        Object monitor = new Object();

        StringRedisTemplate template = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        ListOperations<String, String> listOps = mock(ListOperations.class);

        when(template.opsForValue()).thenReturn(valueOps);
        when(template.opsForList()).thenReturn(listOps);
        when(template.expire(anyString(), any(Duration.class))).thenReturn(true);

        doAnswer(inv -> {
            synchronized (monitor) {
                values.put(inv.getArgument(0), inv.getArgument(1));
            }
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));

        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenAnswer(inv -> {
            synchronized (monitor) {
                return values.putIfAbsent(inv.getArgument(0), inv.getArgument(1)) == null;
            }
        });

        when(valueOps.get(any())).thenAnswer(inv -> {
            synchronized (monitor) {
                return values.get(inv.getArgument(0));
            }
        });

        when(listOps.rightPush(anyString(), anyString())).thenAnswer(inv -> {
            synchronized (monitor) {
                List<String> list = lists.computeIfAbsent(inv.getArgument(0), k -> new ArrayList<>());
                list.add(inv.getArgument(1));
                return (long) list.size();
            }
        });

        when(listOps.size(anyString())).thenAnswer(inv -> {
            synchronized (monitor) {
                List<String> list = lists.get(inv.getArgument(0));
                return list != null ? (long) list.size() : 0L;
            }
        });

        when(template.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenAnswer(inv -> {
            RedisScript<?> script = inv.getArgument(0);
            List<String> keys = inv.getArgument(1);
            Object[] args = inv.getArguments().length > 2 ? extractVarargs(inv.getArguments()) : new Object[0];
            synchronized (monitor) {
                if (script.getResultType() == List.class) {
                    List<String> drained = lists.remove(keys.get(0));
                    if (keys.size() > 1) {
                        values.remove(keys.get(1));
                    }
                    return drained != null ? new ArrayList<>(drained) : List.of();
                }
                if (script.getResultType() == Long.class && args.length > 0) {
                    String current = values.get(keys.get(0));
                    if (args[0].equals(current)) {
                        values.remove(keys.get(0));
                        return 1L;
                    }
                    return 0L;
                }
                return null;
            }
        });

        return template;
    }

    private static Object[] extractVarargs(Object[] allArgs) {
        if (allArgs.length <= 2) {
            return new Object[0];
        }
        if (allArgs.length == 3 && allArgs[2] instanceof Object[] arr) {
            return arr;
        }
        Object[] res = new Object[allArgs.length - 2];
        System.arraycopy(allArgs, 2, res, 0, res.length);
        return res;
    }
}
