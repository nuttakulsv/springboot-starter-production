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
- Anything that touches auth gets a test in `AttackTests` (what would an attacker try?) and, if two requests can race, in `ConcurrencyTests`. A race test should fail when you remove the lock or constraint it guards; try that before you push.
- Changes that might cost performance: run `bench/run.sh` before and after and put both tables in the pull request.
- This is a starter, so the bar for new dependencies is high. If something can be done with the JDK or a dependency that is already here, prefer that.

## Where to start

Issues labelled [good first issue](https://github.com/nuttakulsv/springboot-starter-production/labels/good%20first%20issue) are small and self-contained; [help wanted](https://github.com/nuttakulsv/springboot-starter-production/labels/help%20wanted) are bigger. Comment on one before you start so two people do not do the same work. If you used the template for a real service, an issue saying what you had to change is useful too.

## Reporting a security issue

Please do not open a public issue. See [SECURITY.md](SECURITY.md).
