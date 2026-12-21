# Benchmark

What do the production extras cost? `bench/run.sh` loads this starter and a plain Spring Boot app side by side and prints one table. It is a rough guide for "is anything badly wrong", not a performance claim.

## What is compared

- **starter**: `target/app.jar` from this repository with the `prod` profile: JSON logs with an access log line per request, tracing (recorded, not exported), Prometheus, rate and body limits, problem+json, Argon2id.
- **baseline**: `bench/baseline`, the smallest app that does the same job with the same stack, the way start.spring.io would give it to you: Web MVC, Data JPA, PostgreSQL, Spring Security resource server with the same HS256 JWT, Actuator health. Virtual threads on, like the starter. No extra filters, no log line per request, no Prometheus, no tracing, Hibernate creates the table.

Both run as `java -jar` against the same embedded PostgreSQL 17, one at a time, on a fresh database each round, and take turns going first. The load comes from the harness JVM: a fixed number of threads sending requests back to back with the JDK `HttpClient`, 5 seconds of warm-up, then 10 seconds measured.

| Row | Request |
| --- | --- |
| liveness | `GET /health/live` (starter) or `/actuator/health/liveness` (baseline): the cost of the filter chain alone |
| GET /me with a JWT | verify the token, one primary key lookup, JSON out: a typical authenticated read |
| refresh chain | starter only: `POST /v1/auth/refresh`, each call using the token the previous one returned: an advisory lock, three writes, a new JWT |
| login | starter only: `POST /v1/auth/login`, dominated by Argon2id by design |

## Results

A GitHub-hosted runner, 21 December 2026 ([run](https://github.com/nuttakulsv/springboot-starter-production/actions/runs/50839215571)): 4 vCPUs, each app limited to 2 with `-XX:ActiveProcessorCount=2`, 8 load threads, Java 21, median of 3 rounds with the lowest and highest round in brackets.

|  | this starter | plain Spring Boot |
|---|---|---|
| Jar size | 74 MB | 57 MB |
| Start to ready (JVM launch to readiness 200) | 5.85 s | 3.77 s |
| Memory (RSS) when ready | 351 MB | 273 MB |
| GET liveness | 5,216 req/s (4,799–5,320) · p50 1.4 ms · p99 3.8 ms | 6,227 req/s (6,218–6,303) · p50 1.2 ms · p99 3.0 ms |
| GET /me (JWT + DB read) | 2,861 req/s (2,763–2,928) · p50 2.7 ms · p99 5.8 ms | 3,627 req/s (3,604–3,732) · p50 2.1 ms · p99 4.8 ms |
| Memory (RSS) after the liveness and /me load | 526 MB | 476 MB |
| POST refresh (lock + 3 writes + sign) | 812 req/s (787–824) · p50 9.5 ms · p99 17.7 ms | n/a |
| POST login (Argon2id, 19 MiB) | 53 req/s (52–55) · p50 142.8 ms · p99 266.3 ms | n/a |
| Memory (RSS) after the login load | 1057 MB | n/a |

A single-round run on another hosted runner the same day ([run](https://github.com/nuttakulsv/springboot-starter-production/actions/runs/50847357205)) measured 49% of the baseline on liveness and 70% on `/me`, with refresh and login within a few percent of the table above. Shared runners vary, so read the cheap rows as a range.

In short: 50 to 85% of the bare app's throughput on the cheapest requests, 0.2 to 1 ms more at the median, two seconds more to start and 80 MB more memory at rest. A refresh does a lock and three writes and still takes under 10 ms. Login is the expensive route, by design.

The memory after the login load is the JVM growing its heap because it may (no `-Xmx` in the benchmark, a quarter of the runner's RAM by default), not what the app needs. In a container the Dockerfile caps the heap at 75% of the container's memory limit; 512 MB to 1 GB is a reasonable limit to start from.

## What the extras cost

The starter answers fewer cheap requests per second than the bare app. That is the price of things you want in production, and it shrinks as soon as a request does real work:

- **Tracing.** Every request opens a span and carries a trace context, and with `prod` one in ten is recorded, whether or not a collector is set. Measure without it: `bench/run.sh -Dbench.env.MANAGEMENT_TRACING_ENABLED=false`.
- **The access log line.** One JSON line per request with the request id. Measure without it: `-Dbench.env.LOGGING_LEVEL_HTTP=WARN`.
- **The token version check** (since 0.3.0, after the table above was measured): one primary key lookup per authenticated request, so that a password change invalidates earlier access tokens at once.
- **Rate limit, body limit, request id.** In-memory map lookups; small next to the two above.

Spring Security's own observation spans are turned off in `application.yml` for this reason: left on, they add a span for each security filter on every request.

Login is slow on purpose: Argon2id with OWASP's parameters takes tens of milliseconds and 19 MiB per hash, which is what makes a stolen password table expensive to crack. The login rate limit (`AUTH_RATE_LIMIT_MAX`, 10 per minute per IP) keeps it from being a denial-of-service lever. If your hardware is small, size it from this row.

## Run it yourself

```bash
bench/run.sh                                     # 3 rounds, about 7 minutes
bench/run.sh -Dbench.rounds=1 -Dbench.seconds=5  # a quick look
bench/run.sh -Dbench.cpus=2 -Dbench.threads=8    # what the CI runner uses
```

The table is printed and written to `target/benchmark.md`. On GitHub, **Actions > Benchmark > Run workflow** runs it on a hosted runner and puts the table in the run summary.

Numbers move with everything else running on the machine; on a busy laptop two runs can differ by a factor of two or more. Compare the two columns of one run, never numbers from different machines, and run it before and after a change you suspect.

## Compared with other starters

We read six popular open-source Spring Boot starters and boilerplates on GitHub in December 2026 with one checklist. They are not named: the point is the gap, not the projects. Counts are out of six.

| | popular starters | this starter |
| --- | --- | --- |
| Tests run on real PostgreSQL with only a JDK installed | 0 | yes |
| Context tests that need an external database running | 3 | no |
| Starts on a fresh machine with only a JDK | 2 | yes |
| Median number of tests | 1 | 58 |
| Refresh tokens | 2 | yes |
| ... rotated atomically, reuse revokes the sign-in | 0 | yes |
| ... stored hashed | 0 | yes |
| Password hashing | BCrypt 5, Argon2id 0 | Argon2id |
| A usable JWT secret committed to the repository | 4 | no, refuses to start without one |
| RFC 9457 problem details | 1 | yes, with `errorCode` and `requestId` |
| Request id in error responses | 0 | yes |
| Configuration validated at startup | 1, partly 3 | yes, all problems reported at once |
| Rate limiting | 0 | yes |
| Request body limit | 0 | yes |
| Liveness and readiness probes | 2, partly 1 | yes |
| Prometheus metrics | 1 | yes |
| OpenTelemetry tracing | 0 | yes |
| JSON logs | 0 | yes, with `prod` |
| Flyway or Liquibase migrations | 2 | Flyway |
| Hibernate creates the schema | 3 | no |
| OpenAPI / Swagger UI | 5 | yes |
| Dockerfile | 3 | yes |
| CI | 3 | yes |
| Tests for token tampering | 1 | yes |
| Tests for concurrent auth requests | 0 | yes |

What some of them have and this starter does not, and which may be worth adding (see the [issues](https://github.com/nuttakulsv/springboot-starter-production/issues)):

- access tokens invalidated after a password or role change (one of them stores a credentials stamp in the token)
- account lifecycle: email verification, password change and reset
- fine-grained permissions per role
- translated error and validation messages
- a Gatling load-test suite
- a CodeQL workflow

The checklist was applied by reading each repository's code and configuration; their test suites were not run.
