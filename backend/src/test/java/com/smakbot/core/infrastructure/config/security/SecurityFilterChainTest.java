package com.smakbot.core.infrastructure.config.security;

import com.smakbot.core.domain.model.BotReply;
import com.smakbot.core.domain.model.CheckoutStep;
import com.smakbot.core.domain.ports.in.ManageOrderUseCase;
import com.smakbot.core.domain.ports.in.ProcessMessageUseCase;
import com.smakbot.core.domain.ports.out.ChatSessionRepositoryPort;
import com.smakbot.core.infrastructure.adapter.in.web.GlobalExceptionHandler;
import com.smakbot.core.infrastructure.adapter.in.web.WebChatController;
import com.smakbot.core.infrastructure.service.redis.JwtBlacklistService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = WebChatController.class)
@Import({
        SecurityConfig.class,
        GlobalExceptionHandler.class,
        ChatRateLimitFilter.class,
        JwtAuthenticationFilter.class,
        JwtTokenProvider.class
})
@TestPropertySource(properties = {
        "smakbot.jwt.secret=test-super-secure-jwt-secret-key-at-least-32-bytes-2026!",
        "smakbot.redis.enabled=false"
})
class SecurityFilterChainTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ProcessMessageUseCase processMessageUseCase;

    @MockBean
    private ManageOrderUseCase manageOrderUseCase;

    @MockBean
    private ChatSessionRepositoryPort sessionRepositoryPort;

    @MockBean
    private JwtBlacklistService jwtBlacklistService;

    @MockBean
    private StringRedisTemplate stringRedisTemplate;

    @Test
    void testSecurityFilterChainStartsAndProtectsSwaggerWhileAllowingPublicChat() throws Exception {
        when(processMessageUseCase.process(any()))
                .thenReturn(BotReply.text("Hola").build(CheckoutStep.IDLE));

        mockMvc.perform(post("/api/v1/chat/message")
                        .header("X-Tenant-ID", "smak")
                        .header("X-Session-ID", "chain-test-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"hola\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isForbidden());
    }
}
