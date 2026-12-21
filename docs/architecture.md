# Architecture

The goal is a codebase you can read top to bottom in an afternoon. One package per feature, Spring Data repositories without a layer on top, records for every request and response, and no base classes in production code.

## Layout

```
src/main/java/com/example/app/
  Application.java            @SpringBootApplication, OpenAPI info, bearer security scheme
  config/
    AppProperties.java        every app.* setting as a validated record
  common/
    RequestIdFilter.java      X-Request-Id, logging MDC, one log line per request
    BodyLimitFilter.java      BODY_LIMIT for declared and streamed bodies
    RateLimitFilter.java      per-IP limits, stricter on /v1/auth/**
    Problems.java             builds and writes RFC 9457 bodies
    ProblemDetailsAdvice.java every controller exception -> problem+json
    ApiException.java         throw with a status and an errorCode
    PageResponse.java         {data, meta} for paginated lists
  security/
    SecurityConfig.java       filter chain, JWT encoder/decoder, Argon2id, CORS
    CurrentUserId.java        @CurrentUserId UUID userId in controllers
  auth/                       register, login, refresh, logout; refresh token entity
  users/                      /v1/users/me, the admin list, AdminSeeder
src/main/resources/
  application.yml             env variable mapping, prod profile at the bottom
  db/migration/               Flyway SQL migrations (commit these)
src/test/java/com/example/app/
  LocalPostgres.java          embedded PostgreSQL for tests and local runs
  TestApplication.java        ./mvnw spring-boot:test-run
  E2ETest.java                base class: app on a random port + RestTestClient
```

## Configuration

`application.yml` maps short environment variables (`JWT_SECRET`, `DATABASE_URL`, ...) onto Spring properties. Everything under `app.*` is bound to the `AppProperties` record and checked with Bean Validation before any bean that uses it is created. A bad value stops the app before the web server or the database starts, with one message that lists every rule violation:

```
Binding to target com.example.app.config.AppProperties failed:

    Property: app.jwt.secret
    Value: ""
    Reason: set JWT_SECRET to at least 32 characters, e.g. openssl rand -hex 32

    Property: app.rateLimit.max
    Value: "0"
    Reason: must be greater than or equal to 1
```

A value that cannot be converted to its type at all (`ACCESS_TOKEN_TTL=15min`) is reported on its own, because binding stops there.

Services that need a setting inject `AppProperties` and read typed values: `Duration`, `DataSize`, `List<String>`.

The jar has no default JWT secret; only `./mvnw spring-boot:test-run` and the tests get one, from `src/test/resources/config/application.yml`. The `prod` profile (`SPRING_PROFILES_ACTIVE=prod`, set by the Dockerfile) turns off Swagger UI unless `SWAGGER_ENABLED=true`, and switches logs to ECS JSON.

## Request lifecycle

```
request
  -> Boot's observation filter  trace span (continues an incoming traceparent), http_server_requests metric
  -> RequestIdFilter          request id (X-Request-Id or the trace id), MDC, response header, access log line
  -> CorsFilter               CORS headers, so a browser can read even the 413 and 429 below
  -> BodyLimitFilter          413 for a Content-Length over BODY_LIMIT, counts streamed bodies
  -> RateLimitFilter          429 with Retry-After
  -> Spring Security          security headers, bearer JWT, 401 problem+json
  -> DispatcherServlet
       @Valid on records      400 VALIDATION_FAILED with errors[]
       @PreAuthorize          403 AUTH_FORBIDDEN
       controller -> service -> repository
response

any exception thrown in a controller
  -> ProblemDetailsAdvice     application/problem+json with errorCode and requestId
```

The filters run before Spring Security on purpose. A request with broken JSON, a body that is too big, or no token still gets a request id in its error response, its trace and its metric, and floods are refused before any JWT or database work. Metrics, traces and logs are described in [observability.md](observability.md).

## Database

|            | `./mvnw spring-boot:test-run` and tests     | `./mvnw spring-boot:run`, the jar, Docker |
| ---------- | ------------------------------------------- | ----------------------------------------- |
| Server     | embedded PostgreSQL 17 (zonky), no Docker   | yours, from `DATABASE_URL`                |
| Data       | `./.data/postgres`; tests use a temp folder | your server                               |
| Migrations | Flyway on startup                           | Flyway on startup (`FLYWAY_ENABLED`)      |

The embedded server is a real PostgreSQL started from binaries on the test classpath, so SQL that works locally works in production, and the production jar does not contain it. `LocalPostgres` provides the `DataSource`; Spring Boot's own `DataSource` auto-configuration backs off when it is present.

Hibernate runs with `ddl-auto: validate`: Flyway owns the schema and Hibernate only checks that the entities match it.

## Auth model

- Access token: HS256 JWT with `sub` (user id), `role`, `ver` and `exp`, 15 minutes by default. Spring Security's resource server checks the signature and expiry, and one primary key lookup checks that `ver` still equals the user's `token_version` (tokens without `exp` are refused). `hasRole('admin')` works because the `role` claim becomes the authority `ROLE_admin`.
- Refresh token: 32 random bytes, returned once, stored as a SHA-256 hash. Each sign-in starts a new `family_id`.
- Refresh: the presented token is marked revoked with a conditional `UPDATE ... WHERE revoked_at IS NULL` and a new token is issued in the same family, in one transaction. If two requests race with the same token, only one update matches.
- Reuse: presenting a token that is already revoked means someone kept a copy. Every token in that family is revoked and the request fails with `AUTH_REFRESH_REUSED`. The transaction is marked `noRollbackFor = ApiException.class` so the revocation survives the 401. Other sign-ins of the same user are not affected.
- Logout revokes the family of the given refresh token.
- Password change (`POST /v1/users/me/password`, current password required): deletes every refresh token of the user and bumps `token_version`, so every device is signed out and every earlier access token fails with `AUTH_TOKEN_INVALID`. The caller gets a new sign-in. To make a future role change take effect at once, bump `token_version` the same way.
- Refresh, reuse handling, logout and password change of one user take a PostgreSQL advisory lock on the user id for the length of the transaction, so a revoke never misses a token that a parallel rotation is still inserting. `ConcurrencyTests` fails when the lock is removed.
- Passwords: Argon2id with the OWASP parameters (19 MiB, 2 iterations), NFKC-normalised first. A login for an unknown email still runs one hash check, so response time does not reveal which emails exist.

Error codes you can branch on in a client:

| errorCode                  | When                                                             |
| -------------------------- | ---------------------------------------------------------------- |
| `AUTH_TOKEN_MISSING`       | no `Authorization: Bearer` header on a protected route           |
| `AUTH_TOKEN_INVALID`       | bad signature, wrong algorithm, malformed token                  |
| `AUTH_TOKEN_EXPIRED`       | access token expired, call `/v1/auth/refresh`                    |
| `AUTH_FORBIDDEN`           | authenticated but missing the required role                      |
| `AUTH_INVALID_CREDENTIALS` | wrong email or password (same response for both)                 |
| `AUTH_EMAIL_TAKEN`         | register with an existing email                                  |
| `AUTH_REFRESH_INVALID`     | refresh token not found                                          |
| `AUTH_REFRESH_EXPIRED`     | refresh token past its expiry                                    |
| `AUTH_REFRESH_REUSED`      | refresh token already used or revoked; the family is now revoked |
| `VALIDATION_FAILED`        | request did not match the constraints, see `errors[]`            |

Anything else falls back to the HTTP status name, for example `NOT_FOUND`, `CONTENT_TOO_LARGE` or `TOO_MANY_REQUESTS`.

## Adding a feature

1. Add a migration, e.g. `src/main/resources/db/migration/V2__create_orders.sql`.
2. Create `orders/` with the entity, a `JpaRepository`, a service if there is logic, and a controller with request and response records.
3. Put constraints on the request records (`@NotBlank`, `@Size`, ...) and `@Valid` on the parameter. Throw `ApiException` with an `errorCode` for business errors.
4. Add an e2e test that extends `E2ETest`.

Routes need a valid token unless you add them to `PUBLIC` in `SecurityConfig`.
