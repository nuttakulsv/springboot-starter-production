package com.example.app.security;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.example.app.E2ETest;
import com.example.app.auth.TokenPair;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** What an attacker would try first, each answered with a 4xx and nothing they can use. */
class AttackTests extends E2ETest {

    @Test
    void rejectsATokenWhosePayloadWasEdited() {
        String[] parts = registerUser().tokens().accessToken().split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), UTF_8)
                .replace("\"role\":\"user\"", "\"role\":\"admin\"");
        assertThat(payload).contains("\"role\":\"admin\"");
        String forged = parts[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(UTF_8))
                + "." + parts[2];

        listUsersFails("Bearer " + forged, "AUTH_TOKEN_INVALID");
    }

    @Test
    void rejectsAnAdminTokenSignedWithAnotherKey() {
        var otherKey = new SecretKeySpec("someone-elses-secret-0123456789abcdef".getBytes(UTF_8), "HmacSHA256");
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(UUID.randomUUID().toString())
                .claim("role", "admin")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600))
                .build();
        String forged = new NimbusJwtEncoder(new ImmutableSecret<>(otherKey))
                .encode(JwtEncoderParameters.from(
                        JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();

        listUsersFails("Bearer " + forged, "AUTH_TOKEN_INVALID");
    }

    @Test
    void doesNotAcceptARefreshTokenAsAnAccessToken() {
        TokenPair tokens = registerUser().tokens();
        listUsersFails("Bearer " + tokens.refreshToken(), "AUTH_TOKEN_INVALID");
        listUsersFails(tokens.accessToken(), "AUTH_TOKEN_MISSING"); // no "Bearer " prefix
    }

    @Test
    void ignoresRoleAndIdSentAtRegistration() {
        String email = "mass-" + System.nanoTime() + "@example.com";
        TokenPair tokens = http.post()
                .uri("/v1/auth/register")
                .body(Map.of(
                        "email", email,
                        "password", "correct-horse-battery",
                        "name", "Mallory",
                        "role", "admin",
                        "id", "00000000-0000-0000-0000-000000000001"))
                .exchange()
                .expectStatus()
                .isCreated()
                .returnResult(TokenPair.class)
                .getResponseBody();

        http.get()
                .uri("/v1/users/me")
                .header("Authorization", bearer(tokens))
                .exchange()
                .expectBody()
                .jsonPath("$.role")
                .isEqualTo("user")
                .jsonPath("$.id")
                .value(id -> assertThat(id).isNotEqualTo("00000000-0000-0000-0000-000000000001"));
        http.get()
                .uri("/v1/users")
                .header("Authorization", bearer(tokens))
                .exchange()
                .expectStatus()
                .isForbidden();
    }

    @Test
    void ignoresRoleAndEmailInProfileUpdates() {
        Registered user = registerUser();
        http.patch()
                .uri("/v1/users/me")
                .header("Authorization", bearer(user.tokens()))
                .body(Map.of("name", "Mallory", "role", "admin", "email", "victim@example.com"))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.role")
                .isEqualTo("user")
                .jsonPath("$.email")
                .isEqualTo(user.credentials().email());
    }

    @Test
    void answersHostileJsonWith400AndNoInternals() {
        String deep = "[".repeat(5_000) + "]".repeat(5_000);
        String body = http.post()
                .uri("/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"email\":" + deep + "}")
                .exchange()
                .expectStatus()
                .isBadRequest()
                .returnResult(String.class)
                .getResponseBody();

        assertThat(body).doesNotContainIgnoringCase("exception").doesNotContain("jackson", "at com.", "at org.");
    }

    @Test
    void givesTheSameAnswerForAnUnknownEmailAndAWrongPassword() {
        Credentials known = registerUser().credentials();

        Map<?, ?> unknownEmail = loginFails("nobody-" + System.nanoTime() + "@example.com", known.password());
        Map<?, ?> wrongPassword = loginFails(known.email(), "not-the-password");

        assertThat(unknownEmail.get("errorCode")).isEqualTo(wrongPassword.get("errorCode"));
        assertThat(unknownEmail.get("detail")).isEqualTo(wrongPassword.get("detail"));
    }

    @Test
    void treatsSqlInEmailsAsPlainText() {
        loginFails("x'or'1'='1'--@example.com", "anything-at-all");
        http.post()
                .uri("/v1/auth/login")
                .body(Map.of("email", "' OR 1=1 --", "password", "anything-at-all"))
                .exchange()
                .expectStatus()
                .isBadRequest();
    }

    private void listUsersFails(String authorization, String errorCode) {
        http.get()
                .uri("/v1/users")
                .header("Authorization", authorization)
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectHeader()
                .valueEquals("X-Content-Type-Options", "nosniff")
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo(errorCode);
    }

    private Map<?, ?> loginFails(String email, String password) {
        return http.post()
                .uri("/v1/auth/login")
                .body(Map.of("email", email, "password", password))
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .returnResult(Map.class)
                .getResponseBody();
    }
}
