# Deployment

## Checklist

- `SPRING_PROFILES_ACTIVE=prod` (the Docker image sets it)
- `DATABASE_URL` (`jdbc:postgresql://host:5432/db`), `DATABASE_USERNAME` and `DATABASE_PASSWORD` pointing at PostgreSQL 13 or newer (CI runs against 17). The app refuses to start without a database URL.
- `JWT_SECRET` with at least 32 characters, e.g. `openssl rand -hex 32`. Required: the app does not start without it.
- `TRUST_PROXY=native` if you run behind a load balancer (see below)
- Port 8081 (`MANAGEMENT_PORT`) for Prometheus to scrape. Do not publish it; see [observability.md](observability.md)
- `OTEL_EXPORTER_OTLP_ENDPOINT` if you collect traces
- `CORS_ORIGINS` set if a browser app on another origin calls the API

Swagger UI is off in `prod` unless you set `SWAGGER_ENABLED=true`.

## Docker

The image is built in two stages: a JDK stage that runs Maven and splits the jar into layers, and a runtime stage on `eclipse-temurin:21-jre-alpine` that runs as an unprivileged user. Dependencies and application classes are separate layers, so a code change ships only the small application layer. Test dependencies, including the embedded PostgreSQL binaries, are not in the image.

```bash
docker build -t springboot-starter-production .
docker run --rm -p 8080:8080 \
  -e DATABASE_URL=jdbc:postgresql://db.internal:5432/app \
  -e DATABASE_USERNAME=app -e DATABASE_PASSWORD=... \
  -e JWT_SECRET="$(openssl rand -hex 32)" \
  springboot-starter-production
```

The container has a `HEALTHCHECK` on `/health/live`. `JAVA_TOOL_OPTIONS` defaults to `-XX:MaxRAMPercentage=75`, so the heap follows the container memory limit.

## Docker Compose

`docker-compose.yml` runs PostgreSQL 17 and the app. The app starts once the database is healthy and applies migrations on startup.

```bash
echo "JWT_SECRET=$(openssl rand -hex 32)" > .env
docker compose up --build
```

To create an admin inside the stack, start the app once with `ADMIN_EMAIL` and `ADMIN_PASSWORD` set, for example in `.env` plus the `environment:` block of the `app` service.

## Migrations

Migrations live in `src/main/resources/db/migration` as plain SQL, named `V<number>__<description>.sql`, and are committed to the repository. Flyway applies pending ones on startup and records them in `flyway_schema_history`. When several replicas start at once, Flyway's PostgreSQL lock lets only one of them migrate.

To run migrations as a separate release step instead, set `FLYWAY_ENABLED=false` on the app and run Flyway (the CLI, the Maven plugin, or a one-off container) before the new version takes traffic. Either way, write migrations that the previous version of the app can still run against, so a rolling deploy does not break the old replicas.

## Behind a proxy

Behind nginx, a cloud load balancer or Cloudflare, `request.getRemoteAddr()` is the proxy's address unless Tomcat is told to read `X-Forwarded-For`. That matters for rate limiting, which counts per IP.

| Setup                                         | Setting                                                                 |
| --------------------------------------------- | ----------------------------------------------------------------------- |
| No proxy, the app is exposed directly         | `TRUST_PROXY=none` (default)                                            |
| Proxy or load balancer on a private network   | `TRUST_PROXY=native`                                                    |
| Proxy with a public address, e.g. Cloudflare  | `TRUST_PROXY=native` and `SERVER_TOMCAT_REMOTEIP_TRUSTED_PROXIES=<regex>` |

With `native`, Tomcat only believes `X-Forwarded-For` from addresses matching `server.tomcat.remoteip.internal-proxies` (private and loopback ranges by default), so clients on the internet cannot spoof their IP to dodge the rate limiter. If untrusted clients can also reach the app from a private address, narrow it to your load balancer, e.g. `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES=10\.0\.0\.5`, or keep the app reachable only through the proxy.

## Health checks

- `GET /health/live`: the process is up. Use it for liveness probes and the container healthcheck. It does not touch the database, so a database outage does not get the container restarted in a loop.
- `GET /health/ready`: checks the database connection and Spring Boot's readiness state. Returns 503 with `{"status":"DOWN"}` when the database is unreachable or the app is shutting down. Use it for readiness probes and load balancer target health.

Both are excluded from request logging and rate limiting. The rest of Actuator is not exposed.

## Shutdown

On `SIGTERM` Spring Boot marks the app as not ready, stops accepting new connections, waits for in-flight requests (graceful shutdown is the default, `spring.lifecycle.timeout-per-shutdown-phase` caps it at 30 seconds), then closes the connection pool. If your orchestrator still routes traffic for a few seconds after `SIGTERM`, configure a short pre-stop delay on the platform side.

## Logs

In `prod`, logs are one JSON object per line in [Elastic Common Schema](https://www.elastic.co/guide/en/ecs/current/index.html), with the request id from the logging MDC on every line written while serving a request. Other formats: set `LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash` or `gelf`.

The app never logs request bodies, headers or tokens, so there is nothing to redact. Keep it that way when you add logging.

## Running more than one replica

Everything in the app is stateless except the rate limiter, which counts in memory. With several replicas each one keeps its own counters, so the effective limit is `limit x replicas`. If that matters, replace `RateLimitFilter` with [Bucket4j](https://github.com/bucket4j/bucket4j) and a Redis backend.
