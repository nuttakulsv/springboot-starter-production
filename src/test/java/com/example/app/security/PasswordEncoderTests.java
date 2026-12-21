package com.example.app.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordEncoderTests {

    private final PasswordEncoder encoder = new SecurityConfig().passwordEncoder();

    @Test
    void verifiesTheOriginalPasswordAndRejectsOthers() {
        String hash = encoder.encode("correct horse battery staple");
        assertThat(hash).startsWith("$argon2id$v=19$m=19456,t=2,p=1$");
        assertThat(encoder.matches("correct horse battery staple", hash)).isTrue();
        assertThat(encoder.matches("correct horse battery stapl", hash)).isFalse();
    }

    @Test
    void usesAFreshSaltEachTime() {
        assertThat(encoder.encode("same")).isNotEqualTo(encoder.encode("same"));
    }

    @Test
    void treatsMalformedHashesAsAMismatch() {
        assertThat(encoder.matches("x", "not-a-hash")).isFalse();
        assertThat(encoder.matches("x", "$argon2id$broken")).isFalse();
    }

    @Test
    void normalizesUnicodeSoTheSameThaiPasswordAlwaysMatches() {
        String composed = "รหัส\u0e33ผ่าน"; // sara am as one character
        String decomposed = "รหัส\u0e4d\u0e32ผ่าน"; // nikhahit + sara aa, which looks the same
        assertThat(encoder.matches(decomposed, encoder.encode(composed))).isTrue();
    }

    @Test
    void acceptsLongThaiPasswords() {
        // 40 Thai characters are 120 UTF-8 bytes, past bcrypt's 72-byte limit.
        String password = "ก".repeat(40);
        assertThat(encoder.matches(password, encoder.encode(password))).isTrue();
        assertThat(encoder.matches("ก".repeat(39) + "ข", encoder.encode(password)))
                .isFalse();
    }
}
