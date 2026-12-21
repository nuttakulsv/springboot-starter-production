package com.example.app.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.app.E2ETest;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PasswordChangeTests extends E2ETest {

    @Test
    void signsOutEveryDeviceAndGivesTheCallerANewSignIn() {
        Registered user = registerUser();
        TokenPair phone = user.tokens();
        TokenPair laptop = login(user.credentials());

        TokenPair fresh = changePassword(phone, user.credentials().password(), "another-horse-battery");

        for (TokenPair old : new TokenPair[] {phone, laptop}) {
            assertThat(meStatus(old)).as("old access token").isEqualTo(401);
            assertThat(refreshErrorCode(old)).isEqualTo("AUTH_REFRESH_INVALID");
        }
        assertThat(meStatus(fresh)).isEqualTo(200);
        assertThat(loginStatus(user.credentials().email(), user.credentials().password()))
                .isEqualTo(401);
        assertThat(loginStatus(user.credentials().email(), "another-horse-battery"))
                .isEqualTo(200);
    }

    @Test
    void refusesAWrongCurrentPasswordAndChangesNothing() {
        Registered user = registerUser();

        http.post()
                .uri("/v1/users/me/password")
                .header("Authorization", bearer(user.tokens()))
                .body(Map.of("currentPassword", "not-my-password", "newPassword", "another-horse-battery"))
                .exchange()
                .expectStatus()
                .isForbidden()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("AUTH_INVALID_CREDENTIALS");

        assertThat(meStatus(user.tokens())).isEqualTo(200);
        assertThat(loginStatus(user.credentials().email(), user.credentials().password()))
                .isEqualTo(200);
    }

    @Test
    void validatesTheNewPasswordAndNeedsAToken() {
        Registered user = registerUser();
        http.post()
                .uri("/v1/users/me/password")
                .header("Authorization", bearer(user.tokens()))
                .body(Map.of("currentPassword", user.credentials().password(), "newPassword", "short"))
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errors[0].path")
                .isEqualTo("newPassword");

        http.post()
                .uri("/v1/users/me/password")
                .body(Map.of("currentPassword", "x", "newPassword", "another-horse-battery"))
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("AUTH_TOKEN_MISSING");
    }

    private TokenPair changePassword(TokenPair tokens, String current, String next) {
        return http.post()
                .uri("/v1/users/me/password")
                .header("Authorization", bearer(tokens))
                .body(Map.of("currentPassword", current, "newPassword", next))
                .exchange()
                .expectStatus()
                .isOk()
                .returnResult(TokenPair.class)
                .getResponseBody();
    }

    private int meStatus(TokenPair tokens) {
        return http.get()
                .uri("/v1/users/me")
                .header("Authorization", bearer(tokens))
                .exchange()
                .returnResult(String.class)
                .getStatus()
                .value();
    }

    @SuppressWarnings("unchecked")
    private Object refreshErrorCode(TokenPair tokens) {
        return http.post()
                .uri("/v1/auth/refresh")
                .body(Map.of("refreshToken", tokens.refreshToken()))
                .exchange()
                .returnResult(Map.class)
                .getResponseBody()
                .get("errorCode");
    }

    private int loginStatus(String email, String password) {
        return http.post()
                .uri("/v1/auth/login")
                .body(Map.of("email", email, "password", password))
                .exchange()
                .returnResult(String.class)
                .getStatus()
                .value();
    }
}
