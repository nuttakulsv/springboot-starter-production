package com.example.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;

class PlatformTests extends E2ETest {

    @LocalServerPort
    int port;

    @Test
    void reportsLivenessAndReadiness() {
        http.get()
                .uri("/health/live")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .json("{\"status\":\"UP\"}");
        http.get()
                .uri("/health/ready")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .json("{\"status\":\"UP\"}");
    }

    @Test
    void answersUnknownRoutesWithProblemJson() {
        String token = bearer(registerUser().tokens());
        http.get()
                .uri("/v1/does-not-exist")
                .header("Authorization", token)
                .exchange()
                .expectStatus()
                .isNotFound()
                .expectHeader()
                .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.type")
                .isEqualTo("about:blank")
                .jsonPath("$.title")
                .isEqualTo("Not Found")
                .jsonPath("$.status")
                .isEqualTo(404)
                .jsonPath("$.instance")
                .isEqualTo("/v1/does-not-exist")
                .jsonPath("$.errorCode")
                .isEqualTo("NOT_FOUND");
    }

    @Test
    void requiresATokenEverywhereByDefault() {
        http.get()
                .uri("/v1/does-not-exist")
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("AUTH_TOKEN_MISSING");
    }

    @Test
    void echoesASafeRequestIdAndReplacesUnsafeOnes() {
        http.get()
                .uri("/health/live")
                .header("X-Request-Id", "trace-abc.123")
                .exchange()
                .expectHeader()
                .valueEquals("X-Request-Id", "trace-abc.123");

        String replaced = http.get()
                .uri("/health/live")
                .header("X-Request-Id", "bad id with spaces")
                .exchange()
                .returnResult()
                .getResponseHeaders()
                .getFirst("X-Request-Id");
        assertThat(replaced).matches("[0-9a-f]{32}"); // the trace id
    }

    @Test
    void includesTheRequestIdWhenTheBodyIsNotValidJson() {
        http.post()
                .uri("/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Request-Id", "broken-json")
                .body("{\"email\":")
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("BAD_REQUEST")
                .jsonPath("$.requestId")
                .isEqualTo("broken-json");
    }

    @Test
    void rejectsBodiesOverTheLimit() {
        http.post()
                .uri("/v1/auth/login")
                .body(Map.of("email", "a@example.com", "password", "x".repeat(200_000)))
                .exchange()
                .expectStatus()
                .isEqualTo(413)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("CONTENT_TOO_LARGE");
    }

    @Test
    void rejectsStreamedBodiesOverTheLimit() throws Exception {
        byte[] body = ("{\"email\":\"a@example.com\",\"password\":\"" + "x".repeat(200_000) + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        // An InputStream body has no Content-Length, so the JDK client sends it chunked.
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)))
                .build();
        try (HttpClient client =
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(413);
            assertThat(response.body()).contains("\"errorCode\":\"CONTENT_TOO_LARGE\"");
        }
    }

    @Test
    void setsSecurityHeaders() {
        http.get()
                .uri("/health/live")
                .exchange()
                .expectHeader()
                .valueEquals("X-Content-Type-Options", "nosniff")
                .expectHeader()
                .valueEquals("X-Frame-Options", "DENY")
                .expectHeader()
                .doesNotExist("X-Powered-By");
    }

    @Test
    void allowsOnlyConfiguredCorsOrigins() {
        http.get()
                .uri("/health/live")
                .header("Origin", "https://app.example.com")
                .exchange()
                .expectHeader()
                .valueEquals("Access-Control-Allow-Origin", "https://app.example.com");
        http.get()
                .uri("/health/live")
                .header("Origin", "https://evil.example.com")
                .exchange()
                .expectHeader()
                .doesNotExist("Access-Control-Allow-Origin");
    }

    @Test
    void servesOpenApiFromTheRecords() {
        http.get()
                .uri("/docs/json")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.paths['/v1/auth/register'].post.requestBody.content['application/json'].schema['$ref']")
                .isEqualTo("#/components/schemas/RegisterRequest")
                .jsonPath("$.components.schemas.RegisterRequest.required.length()")
                .isEqualTo(3)
                .jsonPath("$.paths['/v1/users/me'].get.parameters")
                .doesNotExist();
    }
}
