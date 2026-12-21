package com.example.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Races that a single-request test cannot see. Each test releases its calls at the same instant and
 * checks the invariant the code promises, not one lucky ordering. The two token races repeat, because a
 * missing lock only shows up in some interleavings.
 */
class ConcurrencyTests extends E2ETest {

    private static final int PARALLEL = 12;
    private static final int ROUNDS = 15;

    @Test
    void letsExactlyOneOfManyParallelRefreshesWin() {
        String token = registerUser().tokens().refreshToken();

        List<Reply> replies = atOnce(PARALLEL, i -> refresh(token));

        List<Reply> winners = replies.stream().filter(r -> r.status() == 200).toList();
        assertThat(winners).hasSize(1);
        assertThat(replies)
                .filteredOn(r -> r.status() != 200)
                .extracting(Reply::errorCode)
                .containsOnly("AUTH_REFRESH_REUSED");
        // The losers presented a spent token, so the sign-in is revoked, the winner's new token included.
        assertThat(refresh(winners.getFirst().refreshToken()).errorCode()).isEqualTo("AUTH_REFRESH_REUSED");
    }

    @Test
    void neverLeavesALiveTokenWhenAReplayRacesARotation() {
        Credentials user = registerUser().credentials();
        for (int round = 0; round < ROUNDS; round++) {
            String stolen = login(user).refreshToken();
            String current = refresh(stolen).refreshToken(); // the stolen copy is spent now

            List<Reply> replies = atOnce(2, i -> refresh(i == 0 ? current : stolen));

            assertThat(replies.get(1).errorCode()).isEqualTo("AUTH_REFRESH_REUSED");
            Reply rotation = replies.get(0);
            if (rotation.status() == 200) {
                assertThat(refresh(rotation.refreshToken()).status())
                        .as("round %d: token issued during the replay must be revoked", round)
                        .isEqualTo(401);
            }
        }
    }

    @Test
    void neverLeavesALiveTokenWhenLogoutRacesARotation() {
        Credentials user = registerUser().credentials();
        for (int round = 0; round < ROUNDS; round++) {
            String token = login(user).refreshToken();

            List<Reply> replies =
                    atOnce(2, i -> i == 0 ? refresh(token) : post("/v1/auth/logout", Map.of("refreshToken", token)));

            assertThat(replies.get(1).status()).isEqualTo(204);
            Reply rotation = replies.get(0);
            if (rotation.status() == 200) {
                assertThat(refresh(rotation.refreshToken()).status())
                        .as("round %d: token issued during logout must be revoked", round)
                        .isEqualTo(401);
            }
        }
    }

    @Test
    void neverLeavesALiveTokenWhenAPasswordChangeRacesRefreshes() throws Exception {
        Credentials user = registerUser().credentials();
        String password = user.password();
        for (int round = 0; round < ROUNDS; round++) {
            var tokens = login(new Credentials(user.email(), password, user.name()));
            AtomicReference<Reply> newest =
                    new AtomicReference<>(new Reply(200, Map.of("refreshToken", tokens.refreshToken())));
            AtomicBoolean changed = new AtomicBoolean();
            String next = "password-" + round + "-correct-horse";

            try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
                // a client refreshing back to back, so some refresh is always in flight during the change
                Future<?> chain = thread.submit(() -> {
                    while (!changed.get()) {
                        Reply reply = refresh(newest.get().refreshToken());
                        if (reply.status() != 200) {
                            return;
                        }
                        newest.set(reply);
                    }
                });
                Reply change = post(
                        "/v1/users/me/password",
                        Map.of("currentPassword", password, "newPassword", next),
                        bearer(tokens));
                changed.set(true);
                chain.get();
                assertThat(change.status()).isEqualTo(200);
            }
            password = next;

            assertThat(refresh(newest.get().refreshToken()).status())
                    .as("round %d: the refresh chain must not outlive the password change", round)
                    .isEqualTo(401);
            if (newest.get().body().get("accessToken") instanceof String access) {
                assertThat(meStatus("Bearer " + access))
                        .as("round %d: access tokens from before the change must be dead", round)
                        .isEqualTo(401);
            }
        }
    }

    @Test
    void registersAnEmailOnlyOnceUnderLoad() {
        String email = "race-" + System.nanoTime() + "@example.com";

        List<Integer> statuses = atOnce(
                        PARALLEL,
                        i -> post(
                                "/v1/auth/register",
                                Map.of("email", email, "password", "correct-horse-battery", "name", "Racer")))
                .stream()
                .map(Reply::status)
                .toList();

        assertThat(statuses).containsOnlyOnce(201);
        assertThat(statuses).filteredOn(s -> s != 201).containsOnly(409);
    }

    private Reply refresh(String refreshToken) {
        return post("/v1/auth/refresh", Map.of("refreshToken", refreshToken));
    }

    private Reply post(String uri, Object body) {
        return post(uri, body, null);
    }

    @SuppressWarnings("unchecked")
    private Reply post(String uri, Object body, String authorization) {
        var request = http.post().uri(uri).body(body);
        if (authorization != null) {
            request = request.header("Authorization", authorization);
        }
        var result = request.exchange().returnResult(Map.class);
        Map<String, Object> json = result.getResponseBody();
        return new Reply(result.getStatus().value(), json == null ? Map.of() : json);
    }

    private int meStatus(String authorization) {
        return http.get()
                .uri("/v1/users/me")
                .header("Authorization", authorization)
                .exchange()
                .returnResult(String.class)
                .getStatus()
                .value();
    }

    record Reply(int status, Map<String, Object> body) {

        String refreshToken() {
            return (String) body.get("refreshToken");
        }

        Object errorCode() {
            return body.get("errorCode");
        }
    }

    /** Starts n calls on n threads, releases them together and returns their results in order. */
    static <T> List<T> atOnce(int n, IntFunction<T> call) {
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(n)) {
            List<CompletableFuture<T>> calls = IntStream.range(0, n)
                    .mapToObj(i -> CompletableFuture.supplyAsync(
                            () -> {
                                try {
                                    go.await();
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                    throw new IllegalStateException(e);
                                }
                                return call.apply(i);
                            },
                            threads))
                    .toList();
            go.countDown();
            return calls.stream().map(CompletableFuture::join).toList();
        }
    }
}
