# springboot-starter-production

English | [ภาษาไทย](README.th.md)

A Spring Boot 4 starter that runs the moment you clone it and is still the same code when you deploy it: embedded PostgreSQL on your laptop, real PostgreSQL in production, with auth, validation, errors and logging already done.

[![CI](https://github.com/nuttakulsv/springboot-starter-production/actions/workflows/ci.yml/badge.svg)](https://github.com/nuttakulsv/springboot-starter-production/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
![Java](https://img.shields.io/badge/Java-21%20%7C%2025-007396?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F?logo=springboot&logoColor=white)

```console
$ git clone https://github.com/nuttakulsv/springboot-starter-production.git
$ cd springboot-starter-production
$ ./mvnw spring-boot:test-run
...
INFO  LocalPostgres    : Using embedded PostgreSQL on port 58252 (.data/postgres)
INFO  DbMigrate        : Successfully applied 1 migration to schema "public", now at version v1
WARN  SecurityConfig   : JWT_SECRET is not set, using the development default. Set it before deploying.
INFO  TomcatWebServer  : Tomcat started on port 8080 (http) with context path '/'
INFO  Application      : Started Application in 6.102 seconds
```

No Docker, no `createdb`, no `.env` to copy. `spring-boot:test-run` starts the app with a real PostgreSQL 17 server that runs from binaries on the test classpath ([zonky embedded-postgres](https://github.com/zonkyio/embedded-postgres)) and keeps its data in `./.data/postgres`. Set `DATABASE_URL` and run `./mvnw spring-boot:run` (or the jar, or the Docker image) and the same entities and Flyway migrations run on your own server instead. The only thing you need installed is Java 21 or newer.

To start your own service from it, click **Use this template** on GitHub, or clone it and delete `.git`.

It is the Java sibling of [nestjs-starter-production](https://github.com/nuttakulsv/nestjs-starter-production): the same endpoints, request and response bodies and `errorCode`s, so a frontend written against one works against the other. (This one adds `POST /v1/users/me/password`.) (Log lines in this README are shortened.) The same API is also available in Go ([go-starter-production](https://github.com/nuttakulsv/go-starter-production)) and Rust ([rust-starter-production](https://github.com/nuttakulsv/rust-starter-production)), each deployable as a monolith or as api + identity services.

## What you get compared to start.spring.io

|                | start.spring.io (Web, JPA, PostgreSQL)  | this starter                                                                                      |
| -------------- | --------------------------------------- | ------------------------------------------------------------------------------------------------- |
| Database       | needs a running PostgreSQL              | embedded PostgreSQL for dev and tests, any PostgreSQL via `DATABASE_URL`, Flyway SQL migrations   |
| Config         | `application.properties`                | short env names (`JWT_SECRET`, `DATABASE_URL`), a validated `AppProperties` record, `prod` profile |
| Validation     | starter only                            | Bean Validation on request records, field-level errors for body, query and path                   |
| API docs       | none                                    | OpenAPI from the same records (springdoc), Swagger UI at `/docs`                                  |
| Errors         | `{"timestamp","status","error","path"}` | RFC 9457 `application/problem+json` with `errorCode` and `requestId`, everywhere                  |
| Auth           | none                                    | JWT access tokens (Spring Security resource server), rotating refresh tokens with reuse detection, password change that signs out every device, roles, Argon2id |
| Logging        | plain text                              | request ids in every line, ECS JSON in `prod`                                                      |
| Observability  | none                                    | Prometheus on a private port, OpenTelemetry traces, request id = trace id, auth alert counters    |
| HTTP hardening | none                                    | security headers, CORS allowlist, per-IP rate limits (stricter on auth), body size limit         |
| Ops            | none                                    | `/health/live`, `/health/ready`, graceful shutdown, virtual threads, forwarded headers           |
| Tests          | context loads                           | 58 tests over real HTTP on embedded PostgreSQL, including attack and race tests                   |
| Delivery       | none                                    | layered multi-stage Dockerfile, compose with PostgreSQL 17, GitHub Actions on Java 21 and 25      |

## Why

Every new Spring Boot service starts with the same week of plumbing: pick a migration tool, decide on an error format, wire Spring Security for tokens, make the logs readable, get health checks right for the load balancer. Most templates then ask you to run Docker (Testcontainers, compose) before the first request works, or fall back to H2, which is not the database you deploy on.

This repo does the plumbing once, keeps it small enough to read in an afternoon, and removes the setup step for local work while staying on real PostgreSQL. Before writing it we read the popular Spring Boot templates on GitHub and kept what they agree on; see [Where the ideas come from](#where-the-ideas-come-from).

## Quick start

```bash
./mvnw spring-boot:test-run      # http://localhost:8080, docs at /docs
```

Run against your own PostgreSQL:

```bash
export DATABASE_URL=jdbc:postgresql://localhost:5432/app DATABASE_USERNAME=app DATABASE_PASSWORD=app
export JWT_SECRET=$(openssl rand -hex 32)
./mvnw spring-boot:run
```

Create an admin user (works on either database): start the app with `ADMIN_EMAIL` and `ADMIN_PASSWORD` set. It creates the user. If the email is already registered, it promotes that account only when `ADMIN_PASSWORD` is its password.

```bash
ADMIN_EMAIL=admin@example.com ADMIN_PASSWORD=change-me-please ./mvnw spring-boot:test-run
```

Everything in Docker:

```bash
echo "JWT_SECRET=$(openssl rand -hex 32)" > .env
docker compose up --build
```

## The auth flow, from a terminal

`examples/walkthrough.sh` runs this against a local server. Output below is from a real run, tokens shortened.

```console
$ POST /v1/auth/register
{"tokenType":"Bearer","expiresIn":900}

$ POST /v1/auth/login
{"tokenType":"Bearer","expiresIn":900,"refreshToken":"MBsagPxI..."}

$ GET /v1/users/me
{"id":"d58e03f5-bc59-4756-82c5-7384b2b7fc45","email":"somchai+25400@example.com","name":"Somchai","role":"user","createdAt":"2026-12-21T12:38:11.620550Z"}

$ POST /v1/auth/refresh (rotates the refresh token)
{"refreshToken":"jr4w0SSJ..."}

$ POST /v1/auth/refresh with the OLD token (reuse)
{
  "type": "about:blank",
  "title": "Unauthorized",
  "status": 401,
  "detail": "Refresh token was already used. All sessions from this sign-in have been revoked.",
  "instance": "/v1/auth/refresh",
  "errorCode": "AUTH_REFRESH_REUSED",
  "requestId": "91c0af60-14be-4a32-bf7f-7442ee458e23"
}

$ POST /v1/auth/refresh with the NEW token (family already revoked)
{"status":401,"errorCode":"AUTH_REFRESH_REUSED"}
```

A refresh token can be used once. If an old one shows up again, either the client has a bug or someone copied it, and the server cannot tell which. So it revokes every token from that sign-in and both parties have to log in again. Other devices of the same user keep working. `examples/requests.http` has the same flow for the IntelliJ HTTP Client or the VS Code REST Client.

## How it looks in code

A controller with validation, roles and OpenAPI. The request is a record with constraints, the signed-in user comes from the token:

```java
@GetMapping("/me")
public UserResponse me(@CurrentUserId UUID userId) {
    return users.findById(userId).map(UserResponse::of).orElseThrow(UsersController::gone);
}

@PatchMapping("/me")
public UserResponse updateMe(@CurrentUserId UUID userId, @Valid @RequestBody UpdateMeRequest body) {
    return users.rename(userId, body.name()).map(UserResponse::of).orElseThrow(UsersController::gone);
}

@GetMapping
@PreAuthorize("hasRole('admin')")
public PageResponse<UserResponse> list(@Valid @ParameterObject ListUsersQuery query) {
    return users.list(query.page(), query.limit());
}

public record UpdateMeRequest(@NotBlank @Size(max = 100) String name) {}
```

Bad input gets a problem document that a frontend can map straight onto form fields:

```console
$ curl -s localhost:8080/v1/auth/register -H 'content-type: application/json' \
    -d '{"email":"not-an-email","password":"123"}'
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Request validation failed",
  "instance": "/v1/auth/register",
  "errorCode": "VALIDATION_FAILED",
  "requestId": "9a0ad7c2-371f-4d75-9522-11431c7f5b1c",
  "errors": [
    { "path": "email", "message": "must be a well-formed email address" },
    { "path": "name", "message": "must not be blank" },
    { "path": "password", "message": "size must be between 8 and 256" }
  ]
}
```

Throw your own errors with a code the client can branch on:

```java
throw new ApiException(HttpStatus.CONFLICT, "AUTH_EMAIL_TAKEN", "Email is already registered");
```

A broken configuration stops the app before it serves anything or touches the database, with every rule violation listed (a value that cannot be converted at all, such as `ACCESS_TOKEN_TTL=15min`, stops at that value):

```console
$ RATE_LIMIT_MAX=0 REFRESH_TOKEN_TTL=0s java -jar target/app.jar
***************************
APPLICATION FAILED TO START
***************************

Description:

Binding to target com.example.app.config.AppProperties failed:

    Property: app.jwt.secret
    Value: ""
    Reason: set JWT_SECRET to at least 32 characters, e.g. openssl rand -hex 32

    Property: app.rateLimit.max
    Value: "0"
    Reason: must be greater than or equal to 1

    Property: app.jwt.refreshTokenTtl
    Value: "PT0S"
    Reason: must be longer than or equal to 1 second
```

## Tested the way it gets attacked

Every test talks to the running app over HTTP, on real PostgreSQL, so a passing test means the whole stack did the right thing. Besides the usual cases there are two suites most templates do not have:

- **`AttackTests`**: a token with `"role":"admin"` edited into the payload, an admin token signed with another key, a refresh token used as an access token, `"role":"admin"` sent at registration and in profile updates, 5,000 levels of nested JSON, a login that tries to learn which emails exist, SQL in the email field. Each gets a 4xx that tells the attacker nothing.
- **`ConcurrencyTests`**: twelve refreshes of the same token at once (exactly one wins, and the sign-in is revoked because the others presented a spent token), a stolen token replayed while its owner rotates, logout racing a refresh, a password change while a client refreshes back to back, twelve registrations of one email, 100 requests at a limit of 40. The two token races repeat 15 times. When we removed the advisory lock in `AuthService` to check them, both failed within the first two rounds.

## Observability

Prometheus metrics on the management port (8081, never the public one), OpenTelemetry traces as soon as `OTEL_EXPORTER_OTLP_ENDPOINT` is set, and one id shared by the error body, the log lines and the trace. `docker compose --profile observability up` brings Prometheus and Jaeger along. Details, alerts and how to turn each part off: [docs/observability.md](docs/observability.md).

## How it compares

We read six popular open-source Spring Boot starters and boilerplates on GitHub (December 2026) with the same checklist. They are not named here; the point is the gap, not the projects. Counts are out of six:

| | popular starters | this starter |
| --- | --- | --- |
| Tests pass with only a JDK, on real PostgreSQL | 0 | yes |
| Refresh tokens rotated, reuse revokes the sign-in | 0 | yes |
| Refresh tokens stored hashed | 0 | yes |
| A usable JWT secret committed to the repo | 4 | no, the app refuses to start without one |
| RFC 9457 errors with a machine-readable code | 1 | yes |
| Rate limiting, request body limit | 0 | yes |
| Prometheus metrics / OpenTelemetry traces | 1 / 0 | yes / yes |
| Tests for token tampering or role escalation | 1 | yes |
| Tests for concurrent requests on auth | 0 | yes |

What the extras cost, measured against a plain Spring Boot app with the same stack, and what those starters do that this one does not: [docs/benchmark.md](docs/benchmark.md).

## Project layout

```
src/main/java/com/example/app/
  config/      AppProperties: every setting, validated
  common/      request id, rate limit, body limit, problem+json, pagination
  security/    Spring Security, JWT, Argon2id, CORS, @CurrentUserId
  auth/        register, login, refresh, logout, refresh tokens
  users/       /v1/users endpoints, admin seeding
src/main/resources/
  application.yml   env variable mapping and the prod profile
  db/migration/     Flyway SQL migrations
src/test/java/com/example/app/
  LocalPostgres, TestApplication   embedded PostgreSQL for tests and local runs
  *Tests                            e2e tests over real HTTP
docs/          architecture, deployment, observability, benchmark
examples/      requests.http and walkthrough.sh
ops/           Prometheus config for the compose observability profile
bench/         load benchmark: run.sh and the plain Spring Boot baseline (delete it in your service)
```

[docs/architecture.md](docs/architecture.md) walks through the request lifecycle, the database setup and the token model, and how to add a feature. [docs/deployment.md](docs/deployment.md) covers Docker, migrations, running behind a proxy and logs.

To rename the package, move `src/main/java/com/example/app` and `src/test/java/com/example/app` and replace `com.example.app` in both trees; change `groupId` and `artifactId` in `pom.xml`.

## Configuration

All variables are optional for `./mvnw spring-boot:test-run`, which uses a development JWT secret from the test classpath. Anywhere else the app needs `JWT_SECRET`, plus `DATABASE_URL`. A `.env` file in the working directory is read too; see `.env.example`.

| Variable                                    | Default                       | Notes                                                                      |
| ------------------------------------------- | ----------------------------- | -------------------------------------------------------------------------- |
| `SPRING_PROFILES_ACTIVE`                    | none                          | `prod` for production settings                                             |
| `PORT`                                      | `8080`                        |                                                                            |
| `MANAGEMENT_PORT`                           | `8081`                        | `/actuator/prometheus` and `/actuator/health`; keep it private             |
| `OTEL_EXPORTER_OTLP_ENDPOINT`               | unset (no export)             | OpenTelemetry collector, e.g. `http://otel-collector:4318`                 |
| `MANAGEMENT_TRACING_SAMPLING_PROBABILITY`    | `1.0`, `0.1` with `prod`      | share of traces recorded                                                   |
| `LOG_LEVEL`                                 | `INFO`                        | root log level. Readable lines by default, ECS JSON with `prod`            |
| `DATABASE_URL`                              | unset                         | `jdbc:postgresql://host:5432/db`. Unset means embedded with `test-run`     |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD`   | unset                         |                                                                            |
| `DATABASE_POOL_MAX`                         | `10`                          | HikariCP pool size                                                         |
| `FLYWAY_ENABLED`                            | `true`                        | apply migrations on startup                                                |
| `JWT_SECRET`                                | none                          | at least 32 characters, required outside `spring-boot:test-run`            |
| `ACCESS_TOKEN_TTL`                          | `15m`                         | `s`, `m`, `h` or `d`                                                       |
| `REFRESH_TOKEN_TTL`                         | `30d`                         |                                                                            |
| `CORS_ORIGINS`                              | empty (CORS off)              | comma separated, patterns such as `https://*.example.com`, or `*`          |
| `TRUST_PROXY`                               | `none`                        | `native` behind a load balancer, see [deployment](docs/deployment.md)      |
| `BODY_LIMIT`                                | `100KB`                       | request body size                                                          |
| `RATE_LIMIT_MAX`                            | `100`                         | requests per minute per IP, all routes                                     |
| `AUTH_RATE_LIMIT_MAX`                       | `10`                          | requests per minute per IP on `/v1/auth/*`                                 |
| `SWAGGER_ENABLED`                           | `true`, `false` with `prod`   | serves `/docs` and `/docs/json`                                            |
| `ADMIN_EMAIL` / `ADMIN_PASSWORD`            | unset                         | create this admin on startup (see Quick start)                             |

Any other Spring Boot property can be set the usual way, e.g. `SERVER_TOMCAT_THREADS_MAX` or `--spring.jpa.show-sql=true`.

## Commands

| Command                           | What it does                                                    |
| --------------------------------- | --------------------------------------------------------------- |
| `./mvnw spring-boot:test-run`     | run on embedded PostgreSQL, data in `./.data/postgres`          |
| `./mvnw spring-boot:run`          | run on the database in `DATABASE_URL`                           |
| `./mvnw test`                     | unit and e2e tests, on embedded PostgreSQL                      |
| `./mvnw verify`                   | format check, tests and `target/app.jar` (what CI runs)          |
| `./mvnw spotless:apply`           | format the code (palantir-java-format)                          |
| `java -jar target/app.jar`        | run the packaged app                                            |
| `rm -rf .data`                    | throw away the local database                                   |
| `docker compose --profile observability up` | app, PostgreSQL, Prometheus (:9090) and Jaeger (:16686) |
| `bench/run.sh`                    | load benchmark against a plain Spring Boot app, about 7 minutes |

## Removing what you don't need

The packages are independent, so trimming is mostly deleting folders.

- **No auth.** Delete `auth/` and `security/CurrentUserId.java`, change `anyRequest().authenticated()` to `permitAll()` in `SecurityConfig` (or remove Spring Security from `pom.xml` together with `SecurityConfig`), and drop the `refresh_tokens` table in a new migration. `users/` uses `@CurrentUserId`, so it goes too or gets its own way of identifying users.
- **No users module.** Delete `users/` and the `users` table. Auth uses `UserService`, so keep it if you keep auth.
- **Always use a real database.** Delete `LocalPostgres` and `TestApplication` and the `embedded-postgres` dependencies, then give the tests a database, e.g. Testcontainers with `@ServiceConnection` (needs Docker in CI).
- **No benchmark.** Delete `bench/` and `.github/workflows/benchmark.yml`.
- **No metrics or tracing.** See the end of [docs/observability.md](docs/observability.md).
- **No Swagger.** Remove the springdoc dependency, the `@OpenAPIDefinition`/`@SecurityScheme` on `Application`, the `@Schema`/`@Tag` annotations, and the `/docs` entries in `SecurityConfig.PUBLIC`.

## Limitations and FAQ

**Can I use the embedded database in production?** No, and you cannot by accident: it lives on the test classpath, so the jar and the Docker image do not contain it. It is a single local server for development and tests.

**The first run downloads a lot.** The embedded PostgreSQL binaries are about 60 MB per platform and come from Maven Central once; after that they are in `~/.m2`.

**Logout does not invalidate the access token.** Logout ends the refresh token's sign-in; the access token in hand keeps working until it expires (15 minutes by default). A password change is stronger: every access token issued before it stops working at once, because each token carries the user's `token_version` and every request checks it with one primary key lookup. Shorten `ACCESS_TOKEN_TTL` if that window matters to you.

**Refresh tokens travel in the JSON body.** That suits mobile apps and server-to-server clients. For a browser SPA you may prefer an `HttpOnly` cookie. The service logic does not change, only how the controller reads and writes the token.

**Rate limits are per process.** Counters live in memory. With several replicas, use Bucket4j with Redis instead of `RateLimitFilter`.

**Unknown routes answer 401, not 404, without a token.** Every route needs a token unless it is listed in `SecurityConfig.PUBLIC`, so the server does not reveal which routes exist. With a valid token an unknown route is a 404.

**Why Argon2id and not bcrypt?** bcrypt only looks at the first 72 bytes of a password, which is 24 Thai characters, and Spring Security now refuses longer input. Argon2id has no such limit and is OWASP's first choice. Passwords are NFKC-normalised first so สระอำ typed as one character or two still matches.

**Why `spring-boot:test-run` and not Testcontainers or Docker Compose support?** Both need Docker. The test-run pattern is the same one Spring Boot recommends for Testcontainers at development time; only the database comes from a jar instead of a container. If your team already runs Docker, swapping `LocalPostgres` for a Testcontainers `@ServiceConnection` bean is a ten-line change.

**Why no Lombok or MapStruct?** Records cover requests, responses and configuration, and mapping a user to a response is one constructor call. Add them when your entities make the boilerplate hurt.

## Where the ideas come from

Before writing this we read the Spring Boot templates people actually use and kept the parts most of them agree on:

- [JHipster](https://github.com/jhipster/generator-jhipster): JWT through Spring Security's OAuth2 resource server and Nimbus instead of a separate JWT library; problem details; graceful shutdown and health probes.
- [spring-petclinic](https://github.com/spring-projects/spring-petclinic): a `TestApplication` started with `spring-boot:test-run` for local services, `open-in-view=false`, a JDK matrix in CI.
- [sivaprasadreddy/spring-modular-monolith](https://github.com/sivaprasadreddy/spring-modular-monolith) and [generator-springboot](https://github.com/sivaprasadreddy/generator-springboot): Flyway, Spotless, virtual threads, CORS from properties, a layered Dockerfile.
- [nestjs-starter-production](https://github.com/nuttakulsv/nestjs-starter-production): the API, the token model with reuse detection, fail-fast configuration and the zero-setup database, which none of the Java templates above offer.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Bug reports and pull requests are welcome in English or Thai.

## Acknowledgements

- Refresh token rotation with reuse detection follows the refresh token guidance in the OAuth 2.0 Security Best Current Practice ([RFC 9700](https://www.rfc-editor.org/rfc/rfc9700)).
- Error responses follow [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457), Problem Details for HTTP APIs.
- Password hashing parameters come from the [OWASP Password Storage Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html).
- [zonky embedded-postgres](https://github.com/zonkyio/embedded-postgres) makes the zero-setup database possible.

## License

[MIT](LICENSE)
