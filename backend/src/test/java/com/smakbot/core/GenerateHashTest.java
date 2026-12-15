package com.smakbot.core;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertTrue;

class GenerateHashTest {
    @Test
    void bcryptEncoderVerifiesStrongHash() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        String hash = encoder.encode("SamplePassword!2026");
        assertTrue(encoder.matches("SamplePassword!2026", hash));
    }
}
