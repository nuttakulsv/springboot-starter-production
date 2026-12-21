# Observability

Three signals, all on by default and none needing code: Prometheus metrics, OpenTelemetry traces and logs that carry the same id as the trace. `ObservabilityTests` checks each of them, and the CI Docker job checks that Prometheus and Jaeger really receive data from the built image.

## Try it

```bash
echo "JWT_SECRET=$(openssl rand -hex 32)" > .env
OTEL_EXPORTER_OTLP_ENDPOINT=http://jaeger:4318 MANAGEMENT_TRACING_SAMPLING_PROBABILITY=1.0 \
  docker compose --profile observability up --build
```

The image runs with `prod`, which records 10% of traces; `MANAGEMENT_TRACING_SAMPLING_PROBABILITY=1.0` records all of them for the demo. Make a few requests (`examples/walkthrough.sh`), then open Prometheus at http://localhost:9090 (try `auth_login_failures_total`) and Jaeger at http://localhost:16686 (service `springboot-starter-production`).

## Metrics

Prometheus text is served at `/actuator/prometheus` on the **management port**, `MANAGEMENT_PORT` (8081), next to `/actuator/health`. The public port does not serve it at all: without a token it answers 401, with one 404. Keep 8081 reachable from your Prometheus or the cluster network only; the Kubernetes probes stay on the public port (`/health/live`, `/health/ready`).

```yaml
# Prometheus scrape config (ops/prometheus.yml has the compose version)
- job_name: app
  metrics_path: /actuator/prometheus
  static_configs:
    - targets: ['app:8081']
```

What you get without writing code: `http_server_requests_seconds` per route and status, JVM memory, GC and threads, HikariCP pool, Tomcat, process CPU, and two auth counters:

| Metric | Means |
| --- | --- |
| `auth_login_failures_total` | logins rejected for a wrong email or password |
| `auth_refresh_reuse_total` | a refresh token was presented twice and its sign-in revoked: someone has a copy |

Alerts worth starting with:

```promql
# a stolen refresh token is being used
increase(auth_refresh_reuse_total[5m]) > 0

# credential stuffing
rate(auth_login_failures_total[5m]) > 1

# more than 1% of requests fail on our side
sum(rate(http_server_requests_seconds_count{status=~"5.."}[5m]))
  / sum(rate(http_server_requests_seconds_count[5m])) > 0.01
```

Your own counter is two lines, as in `AuthService`:

```java
Counter orders = Counter.builder("orders.placed").register(meterRegistry);
orders.increment();
```

Latency percentiles need histogram buckets, which Boot leaves off to keep the output small. Turn them on per metric with `management.metrics.distribution.percentiles-histogram.http.server.requests=true` and use `histogram_quantile` in Prometheus.

## Traces

Spans go out over OTLP (HTTP/protobuf) as soon as `OTEL_EXPORTER_OTLP_ENDPOINT` is set, e.g. `http://otel-collector:4318`. Unset, nothing leaves the process.

| Variable | Default | Notes |
| --- | --- | --- |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | unset | collector base URL; `/v1/traces` is appended |
| `MANAGEMENT_TRACING_SAMPLING_PROBABILITY` | `1.0`, `0.1` with `prod` | share of new traces that are recorded |
| `OTEL_SERVICE_NAME` | `springboot-starter-production` | from `spring.application.name` |

The OpenTelemetry pair `OTEL_TRACES_SAMPLER=parentbased_traceidratio` with `OTEL_TRACES_SAMPLER_ARG=0.1` works too. `OTEL_TRACES_SAMPLER_ARG` alone is ignored, as the OpenTelemetry specification says, so set both or use the Spring variable.

Incoming W3C `traceparent` headers continue the caller's trace, and its sampling decision wins. Calls you make with a `RestClient` built from Spring's `RestClient.Builder` pass the trace on.

Two choices that differ from Boot's defaults:

- **Spring Security's own spans are off** (`management.observations.enable.spring.security: false`). Left on, every request records a span for each security filter, which buries the spans you care about and visibly slows cheap endpoints. Set it to `true` while you debug security.
- **The exporter uses the JDK's `HttpClient`** instead of OkHttp, which would bring the Kotlin standard library into the jar.

## Logs and the request id

Every request gets an id: the caller's `X-Request-Id` if it is safe (letters, digits, `._:-`, up to 128 characters), otherwise **the trace id**. It is echoed in the `X-Request-Id` response header, returned as `requestId` in every error body, and printed on every log line of the request:

```
INFO ... [ddddb96cd332c62577830a8151776432] http : POST /v1/auth/login 401 441ms
```

With `prod` the same line is ECS JSON with `requestId`, `traceId` and `spanId` fields, so a user's error report leads straight to the log lines and the trace.

## Turning it off

- **Tracing:** `MANAGEMENT_TRACING_ENABLED=false`, or remove `spring-boot-starter-opentelemetry` and `opentelemetry-exporter-sender-jdk` from `pom.xml` (the request id falls back to a UUID).
- **Prometheus:** remove `micrometer-registry-prometheus`, set `management.endpoints.web.exposure.include: health`.
- **The access log line:** `LOGGING_LEVEL_HTTP=WARN`.
