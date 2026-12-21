package com.example.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(
        properties = {
            "app.rate-limit.auth-max=2",
            "springdoc.api-docs.enabled=false",
            "springdoc.swagger-ui.enabled=false"
        })
class ProductionSettingsTests extends E2ETest {

    @LocalServerPort
    int port;

    @Test
    void rateLimitsAuthRoutesMoreStrictlyThanTheRest() throws Exception {
        awayFromAMinuteBoundary();
        Runnable login = () -> http.post()
                .uri("/v1/auth/login")
                .body(Map.of("email", "nobody@example.com", "password", "whatever"))
                .exchange()
                .expectStatus()
                .isUnauthorized();
        login.run();
        login.run();

        // %61 is "a": the same handler, so it counts as an auth call. CORS headers let a browser read the 429.
        HttpResponse<String> limited;
        try (HttpClient client =
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            limited = client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/%61uth/login"))
                            .header("Content-Type", "application/json")
                            .header("Origin", "https://app.example.com")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    "{\"email\":\"nobody@example.com\",\"password\":\"whatever\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(limited.headers().firstValue("Retry-After")).isPresent();
        assertThat(limited.headers().firstValue("Access-Control-Allow-Origin")).hasValue("https://app.example.com");
        assertThat(limited.headers().firstValue("Access-Control-Expose-Headers").orElse(""))
                .contains("Retry-After");
        assertThat(limited.body()).contains("\"errorCode\":\"TOO_MANY_REQUESTS\"");

        http.get().uri("/health/live").exchange().expectStatus().isOk();
    }

    @Test
    void canTurnOffTheDocs() {
        http.get().uri("/docs/json").exchange().expectStatus().isNotFound();
    }
}
