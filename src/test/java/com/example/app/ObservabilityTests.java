package com.example.app;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/** Metrics and traces as production sees them: Prometheus text on the management port, OTLP spans. */
@AutoConfigureMetrics
@AutoConfigureTracing
@Import(ObservabilityTests.CapturedSpans.class)
class ObservabilityTests extends E2ETest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @LocalManagementPort
    int managementPort;

    @Autowired
    SdkTracerProvider tracerProvider;

    @Test
    void servesPrometheusMetricsOnTheManagementPortOnly() throws Exception {
        http.post()
                .uri("/v1/auth/login")
                .body(Map.of("email", "nobody@example.com", "password", "wrong-password"))
                .exchange()
                .expectStatus()
                .isUnauthorized();

        HttpResponse<String> metrics = get("http://localhost:" + managementPort + "/actuator/prometheus");
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.body())
                .contains("http_server_requests_seconds_count{")
                .contains("auth_login_failures_total")
                .contains("auth_refresh_reuse_total")
                .contains("hikaricp_connections_active")
                .contains("jvm_memory_used_bytes");

        // the public port does not serve it at all, signed in or not
        http.get().uri("/actuator/prometheus").exchange().expectStatus().isUnauthorized();
        http.get()
                .uri("/actuator/prometheus")
                .header("Authorization", bearer(registerUser().tokens()))
                .exchange()
                .expectStatus()
                .isNotFound();
    }

    @Test
    void continuesIncomingTracesAndUsesTheTraceIdAsRequestId() {
        http.get()
                .uri("/health/live")
                .header("traceparent", "00-" + TRACE_ID + "-00f067aa0ba902b7-01")
                .exchange()
                .expectHeader()
                .valueEquals("X-Request-Id", TRACE_ID);

        tracerProvider.forceFlush().join(5, TimeUnit.SECONDS);
        assertThat(CapturedSpans.spans)
                .filteredOn(span -> span.getTraceId().equals(TRACE_ID))
                .extracting(SpanData::getName)
                .contains("http get /health/live");
    }

    @Test
    void startsATraceWhenThereIsNone() {
        String requestId = http.get()
                .uri("/health/live")
                .exchange()
                .returnResult()
                .getResponseHeaders()
                .getFirst("X-Request-Id");
        assertThat(requestId).matches("[0-9a-f]{32}");

        tracerProvider.forceFlush().join(5, TimeUnit.SECONDS);
        assertThat(CapturedSpans.spans).anyMatch(span -> span.getTraceId().equals(requestId));
    }

    private static HttpResponse<String> get(String url) throws Exception {
        try (HttpClient client =
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            return client.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    /** Stands in for an OTLP collector: Boot hands every SpanExporter bean the finished spans. */
    @TestConfiguration
    static class CapturedSpans {

        static final List<SpanData> spans = new CopyOnWriteArrayList<>();

        @Bean
        SpanExporter capturingSpanExporter() {
            return new SpanExporter() {
                @Override
                public CompletableResultCode export(Collection<SpanData> batch) {
                    spans.addAll(batch);
                    return CompletableResultCode.ofSuccess();
                }

                @Override
                public CompletableResultCode flush() {
                    return CompletableResultCode.ofSuccess();
                }

                @Override
                public CompletableResultCode shutdown() {
                    return CompletableResultCode.ofSuccess();
                }
            };
        }
    }
}
