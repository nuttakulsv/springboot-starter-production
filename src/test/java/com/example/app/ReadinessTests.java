package com.example.app;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;

/** Closes this context's connection pool, so it gets a context of its own and throws it away after. */
@DirtiesContext
class ReadinessTests extends E2ETest {

    @Autowired
    DataSource dataSource;

    @Test
    void reportsNotReadyWhenTheDatabaseIsGone() throws Exception {
        ((AutoCloseable) dataSource).close();
        http.get()
                .uri("/health/ready")
                .exchange()
                .expectStatus()
                .isEqualTo(503)
                .expectBody()
                .jsonPath("$.status")
                .isEqualTo("DOWN");
        http.get().uri("/health/live").exchange().expectStatus().isOk();
    }
}
