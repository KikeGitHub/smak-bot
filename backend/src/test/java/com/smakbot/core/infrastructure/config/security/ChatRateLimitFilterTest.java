package com.smakbot.core.infrastructure.config.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatRateLimitFilterTest {

    @Test
    @DisplayName("ChatRateLimitFilter devuelve 429 al superar umbral en /api/v1/chat/message, /tracking/** y /reset")
    void testRateLimitsEnforcedAcrossChatEndpoints() throws Exception {
        ChatRateLimitFilter filter = new ChatRateLimitFilter(
                null, new ObjectMapper(), false, 20, 15, 10, 60
        );

        // 1. POST /api/v1/chat/message -> permite 20, bloquea en el 21
        for (int i = 1; i <= 20; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/chat/message");
            req.setRemoteAddr("190.5.10.20");
            req.addHeader("X-Session-ID", "sess-rl-1");
            req.setContent("{\"message\":\"hola\"}".getBytes(StandardCharsets.UTF_8));
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertEquals(200, res.getStatus(), "Petición " + i + " en /message debe pasar");
        }
        MockHttpServletRequest blockedMsg = new MockHttpServletRequest("POST", "/api/v1/chat/message");
        blockedMsg.setRemoteAddr("190.5.10.20");
        blockedMsg.addHeader("X-Session-ID", "sess-rl-1");
        blockedMsg.setContent("{\"message\":\"hola\"}".getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse blockedMsgRes = new MockHttpServletResponse();
        filter.doFilter(blockedMsg, blockedMsgRes, new MockFilterChain());
        assertEquals(429, blockedMsgRes.getStatus());
        assertTrue(blockedMsgRes.getContentAsString().contains("Demasiadas solicitudes"));

        // 2. GET /api/v1/chat/tracking/** -> permite 15, bloquea en el 16
        for (int i = 1; i <= 15; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/chat/tracking/SMAK-ORD-1001");
            req.setRemoteAddr("190.5.10.21");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertEquals(200, res.getStatus(), "Petición " + i + " en /tracking debe pasar");
        }
        MockHttpServletRequest blockedTrk = new MockHttpServletRequest("GET", "/api/v1/chat/tracking/SMAK-ORD-1001");
        blockedTrk.setRemoteAddr("190.5.10.21");
        MockHttpServletResponse blockedTrkRes = new MockHttpServletResponse();
        filter.doFilter(blockedTrk, blockedTrkRes, new MockFilterChain());
        assertEquals(429, blockedTrkRes.getStatus());

        // 3. POST /api/v1/chat/reset -> permite 10, bloquea en el 11
        for (int i = 1; i <= 10; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/chat/reset");
            req.setRemoteAddr("190.5.10.22");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertEquals(200, res.getStatus(), "Petición " + i + " en /reset debe pasar");
        }
        MockHttpServletRequest blockedRst = new MockHttpServletRequest("POST", "/api/v1/chat/reset");
        blockedRst.setRemoteAddr("190.5.10.22");
        MockHttpServletResponse blockedRstRes = new MockHttpServletResponse();
        filter.doFilter(blockedRst, blockedRstRes, new MockFilterChain());
        assertEquals(429, blockedRstRes.getStatus());
    }
}
