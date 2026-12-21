package com.example.app;

import com.example.app.auth.TokenPair;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * Base class for end-to-end tests: the whole app on a random port, on embedded PostgreSQL, called over
 * real HTTP. Subclasses with the same settings share one running app.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import(LocalPostgres.class)
@TestPropertySource(
        properties = {
            "app.rate-limit.max=1000",
            "app.rate-limit.auth-max=1000",
            "app.cors-origins=https://app.example.com"
        })
public abstract class E2ETest {

    private static final AtomicInteger counter = new AtomicInteger();

    @Autowired
    protected RestTestClient http;

    public record Credentials(String email, String password, String name) {}

    public record Registered(Credentials credentials, TokenPair tokens) {}

    protected Registered registerUser() {
        Credentials credentials = new Credentials(
                "user" + counter.incrementAndGet() + "-" + System.nanoTime() + "@example.com",
                "correct-horse-battery",
                "Test User");
        TokenPair tokens = http.post()
                .uri("/v1/auth/register")
                .body(credentials)
                .exchange()
                .expectStatus()
                .isCreated()
                .returnResult(TokenPair.class)
                .getResponseBody();
        return new Registered(credentials, tokens);
    }

    protected TokenPair login(Credentials credentials) {
        return http.post()
                .uri("/v1/auth/login")
                .body(Map.of("email", credentials.email(), "password", credentials.password()))
                .exchange()
                .expectStatus()
                .isOk()
                .returnResult(TokenPair.class)
                .getResponseBody();
    }

    /** The rate limiter counts per clock minute; start a burst well inside one. */
    protected static void awayFromAMinuteBoundary() throws InterruptedException {
        while (System.currentTimeMillis() % 60_000 > 57_000) {
            Thread.sleep(200);
        }
    }

    protected static String bearer(TokenPair tokens) {
        return "Bearer " + tokens.accessToken();
    }
}
