# Changelog

All notable changes to this project are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

## [0.3.0] - 2026-12-22

### Added

- `POST /v1/users/me/password`: needs the current password, signs out every device and invalidates every earlier access token at once (each access token carries the user's `token_version` as `ver`). Rate limited like the auth routes.
- Dependabot (Maven, GitHub Actions, Docker, compose) and a CodeQL workflow.

### Changed

- Refresh, reuse handling, logout and password change of one user share one advisory lock on the user id (was: on the refresh token family). `ConcurrencyTests` has a race between a password change and back-to-back refreshes that fails without it.
- Access tokens without `exp` are refused.
- A failed start no longer prints the rejected `JWT_SECRET` or `ADMIN_PASSWORD`.
- Workflows use actions/checkout v7 and actions/setup-java v6.

## [0.2.0] - 2026-12-21

### Added

- Prometheus metrics at `/actuator/prometheus` on a separate management port (`MANAGEMENT_PORT`, 8081), with `auth_login_failures_total` and `auth_refresh_reuse_total`.
- OpenTelemetry tracing over OTLP, configured with the standard `OTEL_*` variables. The request id defaults to the trace id, so error bodies, logs and traces share one id.
- `docker compose --profile observability up` adds Prometheus and Jaeger; CI checks both receive data.
- `AttackTests` (forged and edited tokens, mass assignment, hostile JSON, login probing, SQL in emails) and `ConcurrencyTests` (parallel refresh, replay and logout racing a rotation, duplicate registration, parallel rate limiting). The two token races fail if the advisory lock in `AuthService` is removed.
- `bench/`: a plain Spring Boot baseline and a load harness, `bench/run.sh`, plus a manual Benchmark workflow. Results in `docs/benchmark.md`.
- `SECURITY.md`, issue and pull request templates.

### Changed

- Spring Security's per-filter observation spans are turned off.
- Trace sampling is set with `MANAGEMENT_TRACING_SAMPLING_PROBABILITY`. `OTEL_TRACES_SAMPLER_ARG` alone is ignored, as the OpenTelemetry specification says; set `OTEL_TRACES_SAMPLER=parentbased_traceidratio` with it.

## [0.1.0] - 2026-12-21

First public release.

### Added

- Spring Boot 4.2 on Java 21 (CI also runs Java 25), Maven wrapper, Spotless with palantir-java-format.
- Spring Data JPA and Flyway SQL migrations. Embedded PostgreSQL 17 for tests and `./mvnw spring-boot:test-run`, any PostgreSQL through `DATABASE_URL` otherwise.
- Settings bound to a validated `AppProperties` record that reports every problem at once; `JWT_SECRET` is required outside local development.
- Bean Validation on request records, OpenAPI from the same records via springdoc, Swagger UI at `/docs`.
- RFC 9457 problem+json errors with `errorCode`, `requestId` and field-level validation errors, also for errors raised before a controller (security, rate limit, body limit).
- Auth: register, login, refresh, logout. Argon2id password hashing, short-lived JWT access tokens through Spring Security's resource server, rotating refresh tokens with reuse detection, `@PreAuthorize` roles, `@CurrentUserId`.
- Users: `GET/PATCH /v1/users/me`, paginated admin list, admin seeding from `ADMIN_EMAIL` / `ADMIN_PASSWORD`.
- Request ids in logs and responses, ECS JSON logs in `prod`, security headers, CORS allowlist, per-IP rate limiting with a stricter limit on auth routes, body size limit, forwarded-header handling.
- `/health/live` and `/health/ready` from Actuator, graceful shutdown, virtual threads.
- Layered Dockerfile, docker compose with PostgreSQL 17, GitHub Actions CI with a Docker smoke test.

[0.3.0]: https://github.com/nuttakulsv/springboot-starter-production/releases/tag/v0.3.0
[0.2.0]: https://github.com/nuttakulsv/springboot-starter-production/releases/tag/v0.2.0
[0.1.0]: https://github.com/nuttakulsv/springboot-starter-production/releases/tag/v0.1.0
