package com.example.app.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.List;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * Every setting the app reads, bound from application.yml (which maps the short env names such as
 * JWT_SECRET). Validated at startup: a bad value stops the app before it serves anything, and
 * Spring Boot lists every problem at once.
 */
@Validated
@ConfigurationProperties("app")
public record AppProperties(
        @Valid @NotNull Jwt jwt,
        List<String> corsOrigins,
        @NotNull DataSize bodyLimit,
        @Valid @NotNull RateLimit rateLimit,
        @Valid Admin admin) {

    public AppProperties {
        corsOrigins = corsOrigins == null
                ? List.of()
                : corsOrigins.stream()
                        .map(String::strip)
                        .filter(s -> !s.isEmpty())
                        .toList();
        admin = admin == null ? new Admin(null, null) : admin;
    }

    public record Jwt(
            @NotNull @Size(min = 32, message = "set JWT_SECRET to at least 32 characters, e.g. openssl rand -hex 32")
            String secret,

            @NotNull @DurationMin(seconds = 1) Duration accessTokenTtl,
            @NotNull @DurationMin(seconds = 1) Duration refreshTokenTtl) {

        public boolean usingDevSecret() {
            return secret.startsWith("dev-only-");
        }
    }

    public record RateLimit(@Min(1) int max, @Min(1) int authMax) {}

    /** Optional. When both are set, {@code users.AdminSeeder} creates or promotes this admin on startup. */
    public record Admin(
            String email,

            @Size(min = 8, message = "must be at least 8 characters (ADMIN_PASSWORD)")
            String password) {

        public Admin {
            email = email == null || email.isBlank() ? null : email.strip().toLowerCase(java.util.Locale.ROOT);
            password = password == null || password.isEmpty() ? null : password;
        }
    }
}
