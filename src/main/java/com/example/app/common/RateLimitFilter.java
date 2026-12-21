package com.example.app.common;

import com.example.app.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Per-IP request limits per minute: RATE_LIMIT_MAX on every route, and AUTH_RATE_LIMIT_MAX on
 * /v1/auth/** and the password change on top of it. Health checks are not counted.
 *
 * <p>ponytail: fixed one-minute window counted in this process. A client can burst up to twice the
 * limit across a window boundary, and with N replicas the effective limit is N times higher. Swap in
 * Bucket4j with a Redis backend when either matters.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class RateLimitFilter extends OncePerRequestFilter {

    private record Window(long minute, Map<String, AtomicInteger> counts) {}

    private final AtomicReference<Window> window = new AtomicReference<>(new Window(-1, Map.of()));
    private final AppProperties.RateLimit limits;
    private final Problems problems;

    public RateLimitFilter(AppProperties props, Problems problems) {
        this.limits = props.rateLimit();
        this.problems = problems;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getServletPath().startsWith("/health/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long now = System.currentTimeMillis();
        long minute = now / 60_000;
        Map<String, AtomicInteger> counts = window.updateAndGet(
                        w -> w.minute() >= minute ? w : new Window(minute, new ConcurrentHashMap<>()))
                .counts();
        String ip = request.getRemoteAddr();
        boolean limited = hit(counts, ip) > limits.max()
                // decoded path: /v1/%61uth/login must count as an auth call too
                || (isAuthRoute(request.getServletPath()) && hit(counts, "auth " + ip) > limits.authMax());
        if (limited) {
            response.setHeader("Retry-After", String.valueOf(60 - (now / 1000) % 60));
            problems.write(
                    request,
                    response,
                    HttpStatus.TOO_MANY_REQUESTS,
                    "TOO_MANY_REQUESTS",
                    "Too many requests, try again later");
            return;
        }
        chain.doFilter(request, response);
    }

    /** Routes that check a password, where guessing must stay slow. */
    private static boolean isAuthRoute(String path) {
        return path.startsWith("/v1/auth/") || path.equals("/v1/users/me/password");
    }

    private static int hit(Map<String, AtomicInteger> counts, String key) {
        return counts.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
    }
}
