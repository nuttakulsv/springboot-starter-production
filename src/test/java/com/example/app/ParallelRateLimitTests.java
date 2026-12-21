package com.example.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "app.rate-limit.max=40")
class ParallelRateLimitTests extends E2ETest {

    @Test
    void countsEveryRequestOnceWhenTheyArriveTogether() throws InterruptedException {
        awayFromAMinuteBoundary();

        List<Integer> statuses = ConcurrencyTests.atOnce(
                100,
                i -> http.get()
                        .uri("/v1/users/me")
                        .exchange()
                        .returnResult()
                        .getStatus()
                        .value());

        // 40 get through to security (401 without a token), the other 60 are turned away
        assertThat(statuses).filteredOn(s -> s == 401).hasSize(40);
        assertThat(statuses).filteredOn(s -> s == 429).hasSize(60);
    }
}
