package com.example.app;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Rough load benchmark, run with bench/run.sh (a single source file, kept out of src/test so that
 * spring-boot:test-run finds one main class). Starts PostgreSQL, then the production jar and the plain
 * Spring Boot app in bench/baseline as separate processes, one at a time, and loads each from this JVM.
 * Repeats that bench.rounds times, alternating which app goes first, and prints the median of each
 * number (with the range of requests per second) as a markdown table. Numbers depend on the machine:
 * compare the two columns of one run, not runs on different machines.
 *
 * <p>Options (system properties): bench.rounds=3, bench.threads=16 load threads, bench.cpus=N CPUs each
 * app may use, bench.warmup=5 and bench.seconds=10 per row, bench.env.NAME=value extra environment for
 * the starter (e.g. -Dbench.env.MANAGEMENT_TRACING_ENABLED=false to see what tracing costs).
 */
public final class Benchmark {

    private static final int ROUNDS = Integer.getInteger("bench.rounds", 3);
    private static final int THREADS = Integer.getInteger("bench.threads", 16);
    private static final Integer APP_CPUS = Integer.getInteger("bench.cpus");
    private static final Duration WARMUP = Duration.ofSeconds(Long.getLong("bench.warmup", 5));
    private static final Duration MEASURE = Duration.ofSeconds(Long.getLong("bench.seconds", 10));
    private static final String SECRET = "benchmark-only-secret-0123456789abcdef0123456789";
    private static final HttpClient HTTP =
            HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    private enum Unit {
        MB,
        SECONDS,
        LOAD
    }

    /** Samples for one cell of the table; each sample holds one or more numbers. */
    private record Cell(Unit unit, List<double[]> samples) {}

    private static final Map<String, Cell[]> TABLE = new LinkedHashMap<>();

    private interface Call {
        int run() throws Exception;
    }

    private interface Worker {
        Call create(int thread) throws Exception;
    }

    private record Scenario(String name, Worker worker) {}

    private interface Setup {
        List<Scenario> run(String baseUrl, String database) throws Exception;
    }

    public static void main(String[] args) throws Exception {
        try (EmbeddedPostgres pg = EmbeddedPostgres.builder().start()) {
            for (int round = 1; round <= ROUNDS; round++) {
                System.out.printf("Round %d of %d%n", round, ROUNDS);
                if (round % 2 == 1) {
                    starter(pg, round);
                    baseline(pg, round);
                } else {
                    baseline(pg, round);
                    starter(pg, round);
                }
            }
        }
        StringBuilder table = new StringBuilder("|  | this starter | plain Spring Boot |\n|---|---|---|\n");
        TABLE.forEach(
                (row, cells) -> table.append("| %s | %s | %s |%n".formatted(row, format(cells[0]), format(cells[1]))));
        String header =
                "Median of %d rounds. Java %s, %d CPUs (each app limited to %s), %d load threads, %ds warm-up + %ds per row"
                        .formatted(
                                ROUNDS,
                                Runtime.version(),
                                Runtime.getRuntime().availableProcessors(),
                                APP_CPUS == null ? "all" : APP_CPUS,
                                THREADS,
                                WARMUP.toSeconds(),
                                MEASURE.toSeconds());
        System.out.printf("%n%s%n%n%s", header, table);
        Files.writeString(Path.of("target/benchmark.md"), header + "\n\n" + table);
    }

    private static void starter(EmbeddedPostgres pg, int round) throws Exception {
        String login = "{\"email\":\"bench@example.com\",\"password\":\"correct-horse-battery\"}";
        measure(0, "this starter", Path.of("target/app.jar"), pg, "starter" + round, "/health/ready", (app, db) -> {
            String register =
                    "{\"email\":\"bench@example.com\",\"password\":\"correct-horse-battery\",\"name\":\"Bench\"}";
            String access = field(post(app + "/v1/auth/register", register).body(), "accessToken");
            return List.of(
                    new Scenario("GET liveness", i -> () -> get(app + "/health/live", null)),
                    new Scenario("GET /me (JWT + DB read)", i -> () -> get(app + "/v1/users/me", access)),
                    new Scenario("POST refresh (lock + 3 writes + sign)", i -> {
                        String[] token = {
                            field(post(app + "/v1/auth/login", login).body(), "refreshToken")
                        };
                        return () -> {
                            HttpResponse<String> r =
                                    post(app + "/v1/auth/refresh", "{\"refreshToken\":\"" + token[0] + "\"}");
                            if (r.statusCode() == 200) {
                                token[0] = field(r.body(), "refreshToken");
                            }
                            return r.statusCode();
                        };
                    }),
                    new Scenario(
                            "POST login (Argon2id, 19 MiB)",
                            i -> () -> post(app + "/v1/auth/login", login).statusCode()));
        });
    }

    private static void baseline(EmbeddedPostgres pg, int round) throws Exception {
        Path jar = Path.of("bench/baseline/target/baseline.jar");
        measure(1, "plain Spring Boot", jar, pg, "baseline" + round, "/actuator/health/readiness", (app, db) -> {
            UUID id = UUID.randomUUID();
            try (Connection c = pg.getDatabase("postgres", db).getConnection();
                    PreparedStatement insert = c.prepareStatement(
                            "insert into users (id, email, name, role, created_at) values (?, ?, ?, ?, ?)")) {
                insert.setObject(1, id);
                insert.setString(2, "bench@example.com");
                insert.setString(3, "Bench");
                insert.setString(4, "user");
                insert.setTimestamp(5, Timestamp.from(Instant.now()));
                insert.executeUpdate();
            }
            String access = sign(id);
            return List.of(
                    new Scenario("GET liveness", i -> () -> get(app + "/actuator/health/liveness", null)),
                    new Scenario("GET /me (JWT + DB read)", i -> () -> get(app + "/me", access)));
        });
    }

    private static void measure(
            int column, String label, Path jar, EmbeddedPostgres pg, String database, String readyPath, Setup setup)
            throws Exception {
        if (!Files.exists(jar)) {
            System.out.println("  skipping " + label + ": " + jar + " is not built");
            return;
        }
        System.out.println("  " + label);
        try (Connection c = pg.getPostgresDatabase().getConnection()) {
            c.createStatement().execute("create database " + database);
        }
        List<String> command = new ArrayList<>(List.of(javaCommand()));
        if (APP_CPUS != null) {
            command.add("-XX:ActiveProcessorCount=" + APP_CPUS);
        }
        command.addAll(List.of("-jar", jar.toString()));
        Path log = Files.createTempFile("bench-" + database, ".log");
        ProcessBuilder builder =
                new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
        int port = freePort();
        Map<String, String> env = builder.environment();
        env.put("SPRING_PROFILES_ACTIVE", "prod");
        env.put("DATABASE_URL", "jdbc:postgresql://localhost:" + pg.getPort() + "/" + database);
        env.put("DATABASE_USERNAME", "postgres");
        env.put("JWT_SECRET", SECRET);
        env.put("PORT", String.valueOf(port));
        env.put("MANAGEMENT_PORT", String.valueOf(freePort()));
        env.put("RATE_LIMIT_MAX", "1000000000");
        env.put("AUTH_RATE_LIMIT_MAX", "1000000000");
        if (column == 0) {
            System.getProperties().stringPropertyNames().stream()
                    .filter(name -> name.startsWith("bench.env."))
                    .forEach(name -> env.put(name.substring("bench.env.".length()), System.getProperty(name)));
        }

        String base = "http://localhost:" + port;
        long started = System.nanoTime();
        Process process = builder.start();
        try {
            while (!ready(base + readyPath)) {
                if (!process.isAlive()) {
                    throw new IllegalStateException(label + " exited during startup, see " + log);
                }
                Thread.sleep(20);
            }
            put("Jar size", column, Unit.MB, Files.size(jar) / (1024.0 * 1024));
            put(
                    "Start to ready (JVM launch to readiness 200)",
                    column,
                    Unit.SECONDS,
                    (System.nanoTime() - started) / 1e9);
            put("Memory (RSS) when ready", column, Unit.MB, rssMb(process.pid()));
            List<Scenario> scenarios = setup.run(base, database);
            for (int i = 0; i < scenarios.size(); i++) {
                put(
                        scenarios.get(i).name(),
                        column,
                        Unit.LOAD,
                        load(scenarios.get(i).worker()));
                if (i == 1) { // the rows both apps have
                    put("Memory (RSS) after the liveness and /me load", column, Unit.MB, rssMb(process.pid()));
                }
            }
            if (scenarios.size() > 2) {
                put("Memory (RSS) after the login load", column, Unit.MB, rssMb(process.pid()));
            }
            Files.delete(log); // kept only when something went wrong
        } finally {
            process.destroy();
            process.waitFor(30, TimeUnit.SECONDS);
        }
    }

    /** Returns {requests per second, p50 ms, p99 ms, errors}. */
    private static double[] load(Worker worker) throws Exception {
        long measureFrom = System.nanoTime() + WARMUP.toNanos();
        long end = measureFrom + MEASURE.toNanos();
        AtomicLong errors = new AtomicLong();
        List<long[]> perThread = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(THREADS)) {
            List<Future<long[]>> futures = new ArrayList<>();
            for (int t = 0; t < THREADS; t++) {
                int thread = t;
                futures.add(threads.submit(() -> {
                    Call call = worker.create(thread);
                    long[] latencies = new long[1 << 14];
                    int n = 0;
                    for (long start = System.nanoTime(); start < end; start = System.nanoTime()) {
                        int status = call.run();
                        if (start >= measureFrom) {
                            if (status >= 400) {
                                errors.incrementAndGet();
                            }
                            if (n == latencies.length) {
                                latencies = Arrays.copyOf(latencies, n * 2);
                            }
                            latencies[n++] = System.nanoTime() - start;
                        }
                    }
                    return Arrays.copyOf(latencies, n);
                }));
            }
            for (Future<long[]> future : futures) {
                perThread.add(future.get());
            }
        }
        long[] all = perThread.stream().flatMapToLong(Arrays::stream).sorted().toArray();
        if (all.length == 0) {
            return new double[] {0, 0, 0, errors.get()};
        }
        return new double[] {
            all.length / (double) MEASURE.toSeconds(),
            all[all.length / 2] / 1e6,
            all[(int) (all.length * 0.99)] / 1e6,
            errors.get()
        };
    }

    private static void put(String row, int column, Unit unit, double... values) {
        Cell[] cells = TABLE.computeIfAbsent(row, k -> new Cell[2]);
        if (cells[column] == null) {
            cells[column] = new Cell(unit, new ArrayList<>());
        }
        cells[column].samples().add(values);
    }

    private static String format(Cell cell) {
        if (cell == null) {
            return "n/a";
        }
        double[] m = new double[cell.samples().getFirst().length];
        for (int i = 0; i < m.length; i++) {
            int index = i;
            double[] sorted =
                    cell.samples().stream().mapToDouble(s -> s[index]).sorted().toArray();
            m[i] = sorted[sorted.length / 2];
        }
        return switch (cell.unit()) {
            case MB -> "%.0f MB".formatted(m[0]);
            case SECONDS -> "%.2f s".formatted(m[0]);
            case LOAD ->
                "%,.0f req/s%s · p50 %.1f ms · p99 %.1f ms%s"
                        .formatted(
                                m[0],
                                cell.samples().size() < 2 ? "" : " (%,.0f–%,.0f)".formatted(min(cell, 0), max(cell, 0)),
                                m[1],
                                m[2],
                                m[3] == 0 ? "" : " · %.0f errors".formatted(m[3]));
        };
    }

    private static double min(Cell cell, int index) {
        return cell.samples().stream().mapToDouble(s -> s[index]).min().orElse(Double.NaN);
    }

    private static double max(Cell cell, int index) {
        return cell.samples().stream().mapToDouble(s -> s[index]).max().orElse(Double.NaN);
    }

    private static boolean ready(String url) throws InterruptedException {
        try {
            return get(url, null) == 200;
        } catch (IOException notYet) {
            return false;
        }
    }

    private static int get(String url, String accessToken) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url));
        if (accessToken != null) {
            request.header("Authorization", "Bearer " + accessToken);
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.discarding())
                .statusCode();
    }

    private static HttpResponse<String> post(String url, String json) throws IOException, InterruptedException {
        return HTTP.send(
                HttpRequest.newBuilder(URI.create(url))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String field(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\":\"([^\"]+)\"").matcher(json);
        if (!m.find()) {
            throw new IllegalStateException("no " + name + " in " + json);
        }
        return m.group(1);
    }

    private static String sign(UUID subject) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(subject.toString())
                .claim("role", "user")
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofHours(1)))
                .build();
        return new NimbusJwtEncoder(new ImmutableSecret<>(new SecretKeySpec(SECRET.getBytes(UTF_8), "HmacSHA256")))
                .encode(JwtEncoderParameters.from(
                        JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private static double rssMb(long pid) {
        try {
            Process ps = new ProcessBuilder("ps", "-o", "rss=", "-p", String.valueOf(pid)).start();
            return Long.parseLong(new String(ps.getInputStream().readAllBytes(), UTF_8).strip()) / 1024.0;
        } catch (IOException | NumberFormatException e) {
            return Double.NaN; // no ps (Windows)
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static String javaCommand() {
        return ProcessHandle.current().info().command().orElse("java");
    }
}
