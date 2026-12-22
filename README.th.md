# springboot-starter-production

[English](README.md) | ภาษาไทย

Spring Boot 4 starter ที่ clone มาแล้วรันได้ทันที ใช้โค้ดชุดเดิมเมื่อ deploy ขึ้น production บนเครื่องนักพัฒนาใช้ embedded PostgreSQL ส่วน production ใช้ PostgreSQL บนเซิร์ฟเวอร์ของเรา พร้อมระบบ auth, validation, error handling และ logging ที่เตรียมไว้ให้แล้ว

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

ไม่ต้องใช้ Docker ไม่ต้องรัน `createdb` และไม่ต้อง copy ไฟล์ `.env` คำสั่ง `spring-boot:test-run` จะเปิดแอปพร้อม PostgreSQL 17 จริง ๆ โดยรันจาก binary ใน test classpath ([zonky embedded-postgres](https://github.com/zonkyio/embedded-postgres)) และเก็บข้อมูลไว้ที่ `./.data/postgres` เมื่อตั้งค่า `DATABASE_URL` แล้วรัน `./mvnw spring-boot:run` (หรือรันจาก jar หรือ Docker image) ก็จะใช้ entity และ Flyway migration ชุดเดิมกับฐานข้อมูลบนเซิร์ฟเวอร์ของเรา สิ่งที่ต้องติดตั้งมีแค่ Java 21 ขึ้นไป

ถ้าจะนำไปใช้เริ่มต้น service ใหม่ ให้กด **Use this template** บน GitHub หรือ clone แล้วลบ `.git` ออก

โปรเจกต์นี้เป็น starter ฝั่ง Java ที่มาคู่กับ [nestjs-starter-production](https://github.com/nuttakulsv/nestjs-starter-production) ทั้งคู่ใช้ endpoint, request body, response body และ `errorCode` เหมือนกัน frontend ที่เขียนให้ตัวหนึ่งจึงใช้กับอีกตัวได้เลย (ตัวนี้เพิ่ม `POST /v1/users/me/password` มาอีกหนึ่ง endpoint และ log ใน README นี้ตัดทอนให้สั้นลง) API ชุดเดียวกันนี้มีเวอร์ชัน Go ([go-starter-production](https://github.com/nuttakulsv/go-starter-production)) และ Rust ([rust-starter-production](https://github.com/nuttakulsv/rust-starter-production)) ด้วย ทั้งสองตัว deploy ได้ทั้งแบบ monolith และแยกเป็น api + identity

## เทียบกับ start.spring.io แล้วได้อะไรบ้าง

| | start.spring.io (Web, JPA, PostgreSQL) | starter นี้ |
| --- | --- | --- |
| ฐานข้อมูล | ต้องมี PostgreSQL รันอยู่แล้ว | embedded PostgreSQL สำหรับ dev และ test ใช้ PostgreSQL ตัวอื่นได้ผ่าน `DATABASE_URL` พร้อม Flyway SQL migration |
| การตั้งค่า | `application.properties` | ชื่อ env สั้น ๆ (`JWT_SECRET`, `DATABASE_URL`), record `AppProperties` ที่มี validation, profile `prod` |
| Validation | มีแค่ starter | Bean Validation บน request record พร้อม error ระดับ field สำหรับ body, query และ path |
| เอกสาร API | ไม่มี | OpenAPI จาก record ชุดเดียวกัน (springdoc), Swagger UI ที่ `/docs` |
| Error | `{"timestamp","status","error","path"}` | ใช้ RFC 9457 `application/problem+json` พร้อม `errorCode` และ `requestId` ทุกกรณี |
| Auth | ไม่มี | JWT access token (Spring Security resource server), refresh token rotation พร้อม reuse detection, เปลี่ยนรหัสผ่านแล้ว sign out ทุกเครื่อง, role, Argon2id |
| Logging | plain text | มี request ID ทุกบรรทัด ใช้ ECS JSON ใน `prod` |
| Observability | ไม่มี | Prometheus บน private port, OpenTelemetry traces, request ID = trace ID, counter สำหรับ alert ด้าน auth |
| HTTP hardening | ไม่มี | security header, CORS allowlist, rate limit ต่อ IP (เข้มงวดขึ้นสำหรับ auth), จำกัดขนาด request body |
| Ops | ไม่มี | `/health/live`, `/health/ready`, graceful shutdown, virtual thread, forwarded header |
| การทดสอบ | ทดสอบว่า context โหลดได้ | ทดสอบ 58 เคสผ่าน HTTP จริงบน embedded PostgreSQL รวมถึงเคสโจมตีและ race condition |
| Build และ deploy | ไม่มี | Dockerfile แบบ multi-stage แยก layer, compose พร้อม PostgreSQL 17, GitHub Actions บน Java 21 และ 25 |

## ทำไมถึงทำ starter นี้

เวลาเริ่ม service ใหม่ด้วย Spring Boot มักเสียเวลาเป็นสัปดาห์ไปกับงานพื้นฐานเดิม ๆ ตั้งแต่เลือกเครื่องมือ migration กำหนดรูปแบบ error ตั้งค่า Spring Security ให้รองรับ token จัด log ให้อ่านง่าย ไปจนถึงตั้งค่า health check ให้ load balancer ใช้งานได้ถูกต้อง template ส่วนใหญ่ยังต้องเปิด Docker (Testcontainers หรือ compose) ก่อนจะส่ง request แรกได้ หรือเลือกใช้ H2 ซึ่งเป็นคนละฐานข้อมูลกับที่ใช้บน production

repo นี้จัดการงานพื้นฐานเหล่านั้นไว้ให้แล้ว โค้ดมีขนาดเล็กพอจะอ่านจบได้ในบ่ายเดียว และเริ่มพัฒนาบนเครื่องได้เลยโดยยังใช้ PostgreSQL จริง ก่อนลงมือเขียน เราอ่าน Spring Boot template ยอดนิยมบน GitHub แล้วเลือกแนวทางที่หลายโปรเจกต์ใช้ตรงกัน ดู [ที่มาของไอเดีย](#ที่มาของไอเดีย)

## เริ่มต้นใช้งาน

```bash
./mvnw spring-boot:test-run      # http://localhost:8080, docs at /docs
```

รันกับ PostgreSQL ของเราเอง

```bash
export DATABASE_URL=jdbc:postgresql://localhost:5432/app DATABASE_USERNAME=app DATABASE_PASSWORD=app
export JWT_SECRET=$(openssl rand -hex 32)
./mvnw spring-boot:run
```

สร้าง admin user ได้ทั้งกับ embedded PostgreSQL และ PostgreSQL ของเราเอง โดยรันแอปพร้อมกำหนด `ADMIN_EMAIL` และ `ADMIN_PASSWORD` ระบบจะสร้าง user ใหม่ให้ ถ้า email นี้มีคนสมัครไว้แล้ว จะปรับ role เป็น admin ก็ต่อเมื่อ `ADMIN_PASSWORD` ตรงกับรหัสผ่านของบัญชีนั้นเท่านั้น

```bash
ADMIN_EMAIL=admin@example.com ADMIN_PASSWORD=change-me-please ./mvnw spring-boot:test-run
```

รันทั้งระบบใน Docker

```bash
echo "JWT_SECRET=$(openssl rand -hex 32)" > .env
docker compose up --build
```

## ลอง auth flow จาก terminal

`examples/walkthrough.sh` ใช้รัน flow นี้กับ local server ตัวอย่าง output ด้านล่างมาจากการรันจริง โดยตัด token ให้สั้นลง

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

refresh token ใช้ได้ครั้งเดียว ถ้ามีการนำ token เก่ามาใช้อีก อาจเป็นเพราะ client มี bug หรือมีคน copy token ไป เซิร์ฟเวอร์แยกสองกรณีนี้ไม่ได้ จึง revoke token ทุกตัวจากการ login ครั้งนั้น และทั้งสองฝั่งต้อง login ใหม่ ส่วนอุปกรณ์อื่นของ user คนเดิมยังใช้งานได้ตามปกติ ใน `examples/requests.http` มี flow เดียวกันให้ลองผ่าน IntelliJ HTTP Client หรือ VS Code REST Client

## ตัวอย่างโค้ด

ตัวอย่าง controller ที่มี validation, role และ OpenAPI ใช้ record ที่กำหนด constraint สำหรับ request และระบุ user ที่ login อยู่จาก token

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

เมื่อข้อมูลไม่ผ่าน validation ระบบจะส่ง problem document ที่ frontend นำ error ไปแสดงตรงกับ field ในฟอร์มได้เลย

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

โยน error ของเราเองพร้อม code ให้ client แยกกรณีได้

```java
throw new ApiException(HttpStatus.CONFLICT, "AUTH_EMAIL_TAKEN", "Email is already registered");
```

ถ้าตั้งค่า config ผิด แอปจะหยุดก่อนรับ request หรือเชื่อมต่อฐานข้อมูล พร้อมแสดงทุกข้อที่ไม่ผ่าน validation (ถ้าแปลงค่าเป็น type ที่ต้องการไม่ได้เลย เช่น `ACCESS_TOKEN_TTL=15min` ระบบจะหยุดที่ค่านั้นทันที)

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

## ทดสอบด้วยวิธีโจมตีจริง

ทุก test ส่ง request ผ่าน HTTP ไปยังแอปที่กำลังรันบน PostgreSQL จริง เมื่อ test ผ่านจึงหมายความว่าทั้ง stack ทำงานได้ถูกต้อง นอกจากเคสทั่วไปแล้วยังมี test อีก 2 ชุดที่ template ส่วนใหญ่ไม่มี

- **`AttackTests`** ทดสอบ token ที่แก้ payload ให้มี `"role":"admin"`, admin token ที่เซ็นด้วย key อื่น, การนำ refresh token มาใช้เป็น access token, การส่ง `"role":"admin"` ตอนสมัครสมาชิกและแก้ไข profile, JSON ซ้อนกัน 5,000 ชั้น, การลอง login เพื่อหาว่า email ไหนมีอยู่ในระบบ และการใส่ SQL ใน field email ทุกกรณีได้ response 4xx โดยไม่เปิดเผยข้อมูลให้ผู้โจมตี
- **`ConcurrencyTests`** ทดสอบการ refresh token ตัวเดียวกันพร้อมกัน 12 ครั้ง (สำเร็จแค่ครั้งเดียว แล้วระบบ revoke token ทั้งหมดจากการ login ครั้งนั้น เพราะ request อื่นส่ง token ที่ใช้ไปแล้ว), การนำ token ที่ขโมยมาใช้ซ้ำขณะที่เจ้าของกำลัง rotate token, การ logout พร้อมกับ refresh, การเปลี่ยนรหัสผ่านขณะที่ client refresh ต่อเนื่อง, การสมัครสมาชิกด้วย email เดียวกันพร้อมกัน 12 ครั้ง และการส่ง 100 request โดยตั้ง rate limit ไว้ที่ 40 request ส่วนเคส race ของ token ทั้ง 2 เคสทดสอบซ้ำ 15 รอบ เมื่อเราลองเอา advisory lock ใน `AuthService` ออก ทั้งสองเคสก็ fail ภายใน 2 รอบแรก

## การติดตามการทำงานของระบบ (Observability)

เปิด Prometheus metrics ผ่าน management port (8081 แยกจาก public port) และเปิด OpenTelemetry traces ทันทีที่กำหนด `OTEL_EXPORTER_OTLP_ENDPOINT` โดยใช้ ID เดียวกันทั้งใน error body, log และ trace คำสั่ง `docker compose --profile observability up` จะเปิด Prometheus และ Jaeger ให้ด้วย ดูรายละเอียด, alert และวิธีปิดแต่ละส่วนได้ที่ [docs/observability.md](docs/observability.md)

## เทียบกับ starter อื่น ๆ

เราอ่าน Spring Boot starter และ boilerplate แบบ open source ยอดนิยม 6 โปรเจกต์บน GitHub (ธันวาคม 2026) โดยใช้ checklist เดียวกัน ตารางนี้เน้นความต่างของ feature จึงไม่ระบุชื่อโปรเจกต์ ตัวเลขนับจากทั้งหมด 6 โปรเจกต์

| | starter ยอดนิยม | starter นี้ |
| --- | --- | --- |
| test ผ่านได้ด้วย JDK เพียงอย่างเดียว บน PostgreSQL จริง | 0 | มี |
| rotate refresh token และ revoke token ทั้งหมดจากการ login ครั้งนั้นเมื่อพบ reuse | 0 | มี |
| เก็บ refresh token ในรูป hash | 0 | มี |
| commit JWT secret ที่ใช้งานได้ไว้ใน repo | 4 | ไม่มี แอปจะไม่ยอม start ถ้าไม่กำหนด secret |
| error ตาม RFC 9457 พร้อม code ที่โปรแกรมอ่านได้ | 1 | มี |
| rate limit และการจำกัดขนาด request body | 0 | มี |
| Prometheus metrics / OpenTelemetry traces | 1 / 0 | มี / มี |
| test กรณีดัดแปลง token หรือยกระดับ role | 1 | มี |
| test กรณีส่ง request ไปที่ auth พร้อมกัน | 0 | มี |

ดูผลกระทบต่อประสิทธิภาพของ feature ที่เพิ่มเข้ามา โดยวัดเทียบกับแอป Spring Boot พื้นฐานที่ใช้ stack เดียวกัน รวมถึง feature ที่ starter เหล่านั้นมีแต่ starter นี้ไม่มี ได้ที่ [docs/benchmark.md](docs/benchmark.md)

## โครงสร้างโปรเจกต์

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

[docs/architecture.md](docs/architecture.md) อธิบาย request lifecycle, การตั้งค่าฐานข้อมูล, token model และวิธีเพิ่ม feature ส่วน [docs/deployment.md](docs/deployment.md) มีรายละเอียดเรื่อง Docker, migration, การรันแอปหลัง proxy และ logging

ถ้าต้องการเปลี่ยนชื่อ package ให้ย้าย `src/main/java/com/example/app` และ `src/test/java/com/example/app` แล้วแทนที่ `com.example.app` ในทั้งสองส่วน จากนั้นแก้ `groupId` และ `artifactId` ใน `pom.xml`

## การตั้งค่า

ถ้าใช้ `./mvnw spring-boot:test-run` จะกำหนดหรือไม่กำหนดตัวแปรเหล่านี้ก็ได้ เพราะใช้ JWT secret สำหรับ dev จาก test classpath ส่วนการรันแบบอื่นทั้งหมดต้องกำหนด `JWT_SECRET` และ `DATABASE_URL` แอปอ่านไฟล์ `.env` ใน working directory ได้เช่นกัน ดูตัวอย่างได้ที่ `.env.example`

| ตัวแปร | ค่าเริ่มต้น | หมายเหตุ |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | ไม่กำหนด | ใช้ `prod` สำหรับการตั้งค่าบน production |
| `PORT` | `8080` | |
| `MANAGEMENT_PORT` | `8081` | `/actuator/prometheus` และ `/actuator/health` ให้เข้าถึงได้เฉพาะภายใน |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | ไม่กำหนด (ไม่ export) | OpenTelemetry collector เช่น `http://otel-collector:4318` |
| `MANAGEMENT_TRACING_SAMPLING_PROBABILITY` | `1.0`, เป็น `0.1` เมื่อใช้ `prod` | สัดส่วนของ trace ที่บันทึก |
| `LOG_LEVEL` | `INFO` | root log level ปกติจะแสดง log แบบอ่านง่าย ใช้ ECS JSON เมื่อเปิด `prod` |
| `DATABASE_URL` | ไม่กำหนด | `jdbc:postgresql://host:5432/db` ถ้าไม่กำหนดจะใช้ embedded PostgreSQL เมื่อรันด้วย `test-run` |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | ไม่กำหนด | |
| `DATABASE_POOL_MAX` | `10` | ขนาด pool ของ HikariCP |
| `FLYWAY_ENABLED` | `true` | รัน migration ตอน start แอป |
| `JWT_SECRET` | ไม่มี | อย่างน้อย 32 ตัวอักษร ต้องกำหนดทุกครั้ง ยกเว้นตอนรัน `spring-boot:test-run` |
| `ACCESS_TOKEN_TTL` | `15m` | `s`, `m`, `h` หรือ `d` |
| `REFRESH_TOKEN_TTL` | `30d` | |
| `CORS_ORIGINS` | ว่าง (ปิด CORS) | คั่นด้วย comma ใช้ pattern เช่น `https://*.example.com` หรือ `*` ได้ |
| `TRUST_PROXY` | `none` | ใช้ `native` เมื่อรันหลัง load balancer ดู [การ deploy](docs/deployment.md) |
| `BODY_LIMIT` | `100KB` | ขนาด request body |
| `RATE_LIMIT_MAX` | `100` | จำนวน request ต่อนาทีต่อ IP สำหรับทุก route |
| `AUTH_RATE_LIMIT_MAX` | `10` | จำนวน request ต่อนาทีต่อ IP สำหรับ `/v1/auth/*` |
| `SWAGGER_ENABLED` | `true`, เป็น `false` เมื่อใช้ `prod` | เปิดให้เข้าถึง `/docs` และ `/docs/json` |
| `ADMIN_EMAIL` / `ADMIN_PASSWORD` | ไม่กำหนด | สร้าง admin ตอน start แอป (ดู Quick start) |

ส่วน property อื่นของ Spring Boot ก็ตั้งค่าได้ตามปกติ เช่น `SERVER_TOMCAT_THREADS_MAX` หรือ `--spring.jpa.show-sql=true`

## คำสั่ง

| คำสั่ง | ใช้ทำอะไร |
| --- | --- |
| `./mvnw spring-boot:test-run` | รันบน embedded PostgreSQL เก็บข้อมูลที่ `./.data/postgres` |
| `./mvnw spring-boot:run` | รันกับฐานข้อมูลใน `DATABASE_URL` |
| `./mvnw test` | รัน unit test และ e2e test บน embedded PostgreSQL |
| `./mvnw verify` | ตรวจ format ของโค้ด รัน test และ build `target/app.jar` (คำสั่งที่ใช้ใน CI) |
| `./mvnw spotless:apply` | จัด format ของโค้ด (palantir-java-format) |
| `java -jar target/app.jar` | รันแอปจาก jar ที่ build แล้ว |
| `rm -rf .data` | ลบฐานข้อมูลบนเครื่องทิ้ง |
| `docker compose --profile observability up` | เปิดแอป, PostgreSQL, Prometheus (:9090) และ Jaeger (:16686) |
| `bench/run.sh` | ทำ load benchmark เทียบกับแอป Spring Boot พื้นฐาน ใช้เวลาประมาณ 7 นาที |

## ตัดส่วนที่ไม่ใช้ออก

package ต่าง ๆ แยกจากกัน เวลาตัดส่วนที่ไม่ใช้ออกส่วนใหญ่จึงแค่ลบโฟลเดอร์

- **ไม่ใช้ auth** ลบ `auth/` และ `security/CurrentUserId.java` เปลี่ยน `anyRequest().authenticated()` เป็น `permitAll()` ใน `SecurityConfig` (หรือลบ Spring Security ออกจาก `pom.xml` พร้อมกับลบ `SecurityConfig`) แล้วเพิ่ม migration ใหม่สำหรับ drop ตาราง `refresh_tokens` ส่วน `users/` ใช้ `@CurrentUserId` อยู่ จึงต้องลบออกด้วยหรือเปลี่ยนวิธีระบุ user
- **ไม่ใช้ users module** ลบ `users/` และตาราง `users` ส่วน auth ใช้ `UserService` อยู่ ถ้ายังใช้ auth ก็ต้องเก็บ service นี้ไว้
- **ใช้ฐานข้อมูลภายนอกเสมอ** ลบ `LocalPostgres`, `TestApplication` และ dependency ของ `embedded-postgres` แล้วเตรียมฐานข้อมูลสำหรับ test เช่น ใช้ Testcontainers กับ `@ServiceConnection` (ต้องมี Docker ใน CI)
- **ไม่ใช้ benchmark** ลบ `bench/` และ `.github/workflows/benchmark.yml`
- **ไม่ใช้ metrics หรือ tracing** ดูตอนท้ายของ [docs/observability.md](docs/observability.md)
- **ไม่ใช้ Swagger** ลบ dependency ของ springdoc, `@OpenAPIDefinition`/`@SecurityScheme` บน `Application`, annotation `@Schema`/`@Tag` และรายการ `/docs` ใน `SecurityConfig.PUBLIC`

## ข้อจำกัดและคำถามที่พบบ่อย

**ใช้ embedded database บน production ได้ไหม?** ไม่ได้ และไม่มีทางเผลอใช้ด้วย เพราะอยู่ใน test classpath เท่านั้น ทั้ง jar และ Docker image จึงไม่มี embedded database ตัวนี้ มีไว้สำหรับพัฒนาและทดสอบ เป็น PostgreSQL server ตัวเดียวที่รันอยู่บนเครื่อง

**รันครั้งแรกต้องดาวน์โหลดเยอะ** binary ของ embedded PostgreSQL มีขนาดประมาณ 60 MB ต่อแพลตฟอร์ม ดาวน์โหลดจาก Maven Central แค่ครั้งเดียว หลังจากนั้นใช้ไฟล์ที่อยู่ใน `~/.m2`

**Logout แล้ว access token ยังใช้ได้อยู่** logout ปิด sign-in ของ refresh token นั้น แต่ access token ที่ถืออยู่ยังใช้ได้จนหมดอายุ (ค่าเริ่มต้นคือ 15 นาที) ส่วนการเปลี่ยนรหัสผ่านมีผลทันที access token ทุกตัวที่ออกก่อนหน้าจะใช้ไม่ได้ เพราะ token มี `token_version` ของ user ติดไปด้วย และทุก request เช็กค่านี้ด้วยการค้น primary key หนึ่งครั้ง ถ้าช่วงเวลานี้สำคัญกับระบบของเรา ก็ลดค่า `ACCESS_TOKEN_TTL` ลงได้

**Refresh token ส่งผ่าน JSON body** เหมาะกับแอปบนมือถือและ client แบบ server-to-server ถ้าเขียน SPA บน browser อาจเลือกใช้ cookie แบบ `HttpOnly` แทนได้ logic ใน service ใช้เหมือนเดิม แก้แค่วิธีรับและส่ง token ใน controller

**Rate limit คิดแยกกันในแต่ละ process** ตัวนับเก็บอยู่ใน memory ถ้ารันหลาย replica ให้ใช้ Bucket4j กับ Redis แทน `RateLimitFilter`

**ถ้าไม่มี token แล้วเรียก route ที่ไม่มีอยู่ จะได้ 401 แทน 404** ทุก route ต้องใช้ token ยกเว้น route ใน `SecurityConfig.PUBLIC` เพื่อให้เซิร์ฟเวอร์ไม่เปิดเผยว่ามี route ไหนอยู่บ้าง ถ้ามี token ที่ valid แล้วเรียก route ที่ไม่มีอยู่ จะได้ 404

**ทำไมเลือก Argon2id แทน bcrypt?** bcrypt ดูแค่ 72 byte แรกของ password ซึ่งเท่ากับอักษรไทย 24 ตัว และตอนนี้ Spring Security จะไม่รับ password ที่ยาวเกินนั้น Argon2id ไม่มีข้อจำกัดนี้และเป็นตัวเลือกอันดับแรกของ OWASP ระบบจะ normalize password แบบ NFKC ก่อน เพื่อให้สระอำที่พิมพ์เป็นอักขระเดียวหรือแยกเป็นสองอักขระยังตรงกัน

**ทำไมใช้ `spring-boot:test-run` แทน Testcontainers หรือ Docker Compose support?** ทั้งสองอย่างต้องใช้ Docker รูปแบบการใช้ test-run นี้เป็นแนวทางเดียวกับที่ Spring Boot แนะนำสำหรับ Testcontainers ตอนพัฒนา ต่างกันแค่ฐานข้อมูลรันจาก jar แทน container ถ้าทีมใช้ Docker อยู่แล้ว สามารถเปลี่ยน `LocalPostgres` เป็น bean สำหรับ Testcontainers ที่มี `@ServiceConnection` ได้ด้วยโค้ดประมาณสิบบรรทัด

**ทำไมไม่มี Lombok หรือ MapStruct?** record รองรับทั้ง request, response และ config อยู่แล้ว การ map ข้อมูล user เป็น response ก็แค่เรียก constructor ครั้งเดียว ค่อยเพิ่ม library เหล่านี้เมื่อ entity มี boilerplate เยอะจนเขียนลำบาก

## ที่มาของไอเดีย

ก่อนลงมือเขียน เราอ่าน Spring Boot template ที่คนใช้กันจริง แล้วเลือกส่วนที่โปรเจกต์ส่วนใหญ่ใช้แนวทางเดียวกัน

- [JHipster](https://github.com/jhipster/generator-jhipster) ใช้ JWT ผ่าน OAuth2 resource server ของ Spring Security และ Nimbus แทนการใช้ JWT library แยกต่างหาก รวมถึง problem details, graceful shutdown และ health probe
- [spring-petclinic](https://github.com/spring-projects/spring-petclinic) ใช้ `TestApplication` ที่รันด้วย `spring-boot:test-run` สำหรับ service บนเครื่อง, `open-in-view=false` และทดสอบหลายเวอร์ชันของ JDK ใน CI
- [sivaprasadreddy/spring-modular-monolith](https://github.com/sivaprasadreddy/spring-modular-monolith) และ [generator-springboot](https://github.com/sivaprasadreddy/generator-springboot) ใช้ Flyway, Spotless, virtual thread, ตั้งค่า CORS จาก property และใช้ Dockerfile แบบแยก layer
- [nestjs-starter-production](https://github.com/nuttakulsv/nestjs-starter-production) เป็นที่มาของ API, token model ที่มี reuse detection, config แบบ fail-fast และฐานข้อมูลที่ไม่ต้องตั้งค่า ซึ่ง template ฝั่ง Java ด้านบนยังไม่มี

## ร่วมพัฒนา

ดู [CONTRIBUTING.md](CONTRIBUTING.md) แจ้ง bug หรือส่ง pull request ได้ทั้งภาษาอังกฤษและภาษาไทย

## เครดิต

- refresh token rotation พร้อม reuse detection อ้างอิงแนวทางเรื่อง refresh token ใน OAuth 2.0 Security Best Current Practice ([RFC 9700](https://www.rfc-editor.org/rfc/rfc9700))
- error response ใช้รูปแบบตาม [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) (Problem Details for HTTP APIs)
- parameter สำหรับ hash password อ้างอิงจาก [OWASP Password Storage Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html)
- [zonky embedded-postgres](https://github.com/zonkyio/embedded-postgres) ช่วยให้ใช้ฐานข้อมูลได้ทันทีโดยไม่ต้องตั้งค่า

## สัญญาอนุญาต

[MIT](LICENSE)
