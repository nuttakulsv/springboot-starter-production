package com.example.app.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.app.E2ETest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

class AuthTests extends E2ETest {

    @Autowired
    JwtEncoder jwtEncoder;

    @Test
    void registersAUserNormalizingTheEmail() {
        TokenPair tokens = http.post()
                .uri("/v1/auth/register")
                .body(Map.of("email", "  Somchai@Example.COM ", "password", "correct-horse-battery", "name", "Somchai"))
                .exchange()
                .expectStatus()
                .isCreated()
                .returnResult(TokenPair.class)
                .getResponseBody();
        assertThat(tokens.tokenType()).isEqualTo("Bearer");
        assertThat(tokens.expiresIn()).isEqualTo(900);
        assertThat(tokens.accessToken()).isNotBlank();
        assertThat(tokens.refreshToken()).isNotBlank();

        http.get()
                .uri("/v1/users/me")
                .header("Authorization", bearer(tokens))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.email")
                .isEqualTo("somchai@example.com")
                .jsonPath("$.role")
                .isEqualTo("user")
                .jsonPath("$.passwordHash")
                .doesNotExist();
    }

    @Test
    void rejectsADuplicateEmail() {
        Credentials existing = registerUser().credentials();
        http.post()
                .uri("/v1/auth/register")
                .body(new Credentials(existing.email().toUpperCase(), existing.password(), existing.name()))
                .exchange()
                .expectStatus()
                .isEqualTo(409)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("AUTH_EMAIL_TAKEN");
    }

    @Test
    void logsInWithTheRightPasswordOnly() {
        Credentials credentials = registerUser().credentials();
        login(credentials);

        Map<?, ?> wrong = loginFails(credentials.email(), "not-the-password");
        Map<?, ?> unknown = loginFails("nobody@example.com", "not-the-password");
        assertThat(wrong.get("errorCode")).isEqualTo("AUTH_INVALID_CREDENTIALS");
        assertThat(unknown.get("errorCode")).isEqualTo("AUTH_INVALID_CREDENTIALS");
        assertThat(unknown.get("detail")).isEqualTo(wrong.get("detail"));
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

    @Test
    void rotatesRefreshTokens() {
        TokenPair first = registerUser().tokens();
        TokenPair second = refresh(first.refreshToken());
        assertThat(second.refreshToken()).isNotEqualTo(first.refreshToken());
        refresh(second.refreshToken());
    }

    @Test
    void revokesTheWholeFamilyWhenAnOldRefreshTokenIsReused() {
        TokenPair original = registerUser().tokens();
        TokenPair rotated = refresh(original.refreshToken());

        refreshFails(original.refreshToken(), "AUTH_REFRESH_REUSED");
        // Whoever holds the newer token, the user or an attacker, is signed out too.
        refreshFails(rotated.refreshToken(), "AUTH_REFRESH_REUSED");
    }

    @Test
    void keepsSeparateSignInsIndependent() {
        Registered user = registerUser();
        TokenPair second = login(user.credentials());

        http.post()
                .uri("/v1/auth/logout")
                .body(Map.of("refreshToken", user.tokens().refreshToken()))
                .exchange()
                .expectStatus()
                .isNoContent();

        refreshFails(user.tokens().refreshToken(), "AUTH_REFRESH_REUSED");
        refresh(second.refreshToken());
    }

    @Test
    void ignoresAStaleAccessTokenOnPublicRoutes() {
        TokenPair tokens = registerUser().tokens();
        http.post()
                .uri("/v1/auth/refresh")
                .header("Authorization", "Bearer expired-or-garbage")
                .body(Map.of("refreshToken", tokens.refreshToken()))
                .exchange()
                .expectStatus()
                .isOk();
    }

    @Test
    void rejectsUnknownRefreshTokens() {
        refreshFails("made-up", "AUTH_REFRESH_INVALID");
    }

    @Test
    void distinguishesMissingInvalidAndExpiredAccessTokens() {
        TokenPair tokens = registerUser().tokens();
        meFails(null, "AUTH_TOKEN_MISSING");
        meFails(bearer(tokens) + "x", "AUTH_TOKEN_INVALID");
        meFails("Bearer two words", "AUTH_TOKEN_INVALID");

        String payload = tokens.accessToken().split("\\.")[1];
        String unsigned = Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
                + "." + payload + ".";
        meFails("Bearer " + unsigned, "AUTH_TOKEN_INVALID");

        Instant past = Instant.now().minus(Duration.ofHours(1));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject("00000000-0000-0000-0000-000000000000")
                .claim("role", "user")
                .issuedAt(past)
                .expiresAt(past.plus(Duration.ofMinutes(15)))
                .build();
        String expired = jwtEncoder
                .encode(JwtEncoderParameters.from(
                        JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        meFails("Bearer " + expired, "AUTH_TOKEN_EXPIRED");
    }

    @Test
    void rejectsATokenThatNeverExpiresAndOneFromAnOlderPassword() {
        TokenPair tokens = registerUser().tokens();
        String userId = http.get()
                .uri("/v1/users/me")
                .header("Authorization", bearer(tokens))
                .exchange()
                .returnResult(Map.class)
                .getResponseBody()
                .get("id")
                .toString();

        meFails("Bearer " + sign(userId, 0, null), "AUTH_TOKEN_INVALID"); // no exp
        meFails("Bearer " + sign(userId, 7, Instant.now().plusSeconds(600)), "AUTH_TOKEN_INVALID"); // stale ver
        http.get() // control: the same token with exp and the current version works
                .uri("/v1/users/me")
                .header(
                        "Authorization",
                        "Bearer " + sign(userId, 0, Instant.now().plusSeconds(600)))
                .exchange()
                .expectStatus()
                .isOk();
    }

    private String sign(String userId, int version, Instant expiresAt) {
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .subject(userId)
                .claim("role", "user")
                .claim("ver", version)
                .issuedAt(Instant.now());
        if (expiresAt != null) {
            claims.expiresAt(expiresAt);
        }
        return jwtEncoder
                .encode(JwtEncoderParameters.from(
                        JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
                .getTokenValue();
    }

    @Test
    void returnsFieldLevelValidationErrors() {
        http.post()
                .uri("/v1/auth/register")
                .body(Map.of("email", "not-an-email", "password", "short"))
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectHeader()
                .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("VALIDATION_FAILED")
                .jsonPath("$.errors[*].path")
                .isEqualTo(List.of("email", "name", "password"));
    }

    @Test
    void rejectsControlCharactersInNames() {
        http.post()
                .uri("/v1/auth/register")
                .body(Map.of("email", "nul@example.com", "password", "correct-horse-battery", "name", "a\u0000b"))
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errors[*].path")
                .isEqualTo(List.of("name"));
    }

    private TokenPair refresh(String refreshToken) {
        return http.post()
                .uri("/v1/auth/refresh")
                .body(Map.of("refreshToken", refreshToken))
                .exchange()
                .expectStatus()
                .isOk()
                .returnResult(TokenPair.class)
                .getResponseBody();
    }

    private void refreshFails(String refreshToken, String errorCode) {
        http.post()
                .uri("/v1/auth/refresh")
                .body(Map.of("refreshToken", refreshToken))
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo(errorCode);
    }

    private void meFails(String authorization, String errorCode) {
        var request = http.get().uri("/v1/users/me");
        if (authorization != null) {
            request = request.header("Authorization", authorization);
        }
        request.exchange()
                .expectStatus()
                .isUnauthorized()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo(errorCode);
    }
}
