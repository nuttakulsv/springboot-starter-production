# Changelog

All notable changes to this project are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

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

[0.1.0]: https://github.com/nuttakulsv/springboot-starter-production/releases/tag/v0.1.0
