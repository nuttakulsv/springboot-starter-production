# Contributing

Thanks for taking the time. Issues and pull requests are welcome in English or Thai.

## Setup

```bash
./mvnw spring-boot:test-run
```

No database or Docker needed, the app runs on embedded PostgreSQL. Java 21 or newer is the only requirement.

## Before opening a pull request

```bash
./mvnw spotless:apply   # format
./mvnw verify           # format check, unit and e2e tests, package
```

- Keep changes focused. One feature or fix per pull request.
- Schema changes go in a new Flyway migration (`src/main/resources/db/migration/V<next>__<description>.sql`). Never edit a migration that has been released.
- New endpoints need an e2e test that extends `E2ETest`.
- This is a starter, so the bar for new dependencies is high. If something can be done with the JDK or a dependency that is already here, prefer that.

## Reporting a security issue

Please do not open a public issue. Use GitHub's private vulnerability reporting on this repository instead.
