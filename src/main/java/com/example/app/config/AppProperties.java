package com.example.app.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * Every setting the app reads, bound from application.yml (which maps the short env names such as
 * JWT_SECRET). Validated at startup: a bad value stops the app before it serves anything, and
 * Spring Boot lists every problem at once. Secrets are checked with {@code @AssertTrue} methods rather than
 * {@code @Size} on the field, because a failed start prints the rejected value of a field.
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
            @NotNull(message = "set JWT_SECRET") String secret,
            @NotNull @DurationMin(seconds = 1) Duration accessTokenTtl,
            @NotNull @DurationMin(seconds = 1) Duration refreshTokenTtl) {

        @AssertTrue(message = "set JWT_SECRET to at least 32 characters, e.g. openssl rand -hex 32")
        public boolean isSecretLongEnough() {
            return secret == null || secret.length() >= 32;
        }

        public boolean usingDevSecret() {
            return secret.startsWith("dev-only-");
        }

        @Override
        public String toString() {
            return "Jwt[secret=(hidden), accessTokenTtl=%s, refreshTokenTtl=%s]"
                    .formatted(accessTokenTtl, refreshTokenTtl);
        }
    }

    public record RateLimit(@Min(1) int max, @Min(1) int authMax) {}

    /** Optional. When both are set, {@code users.AdminSeeder} creates or promotes this admin on startup. */
    public record Admin(String email, String password) {

        public Admin {
            email = email == null || email.isBlank() ? null : email.strip().toLowerCase(java.util.Locale.ROOT);
            password = password == null || password.isEmpty() ? null : password;
        }

        @AssertTrue(message = "must be at least 8 characters (ADMIN_PASSWORD)")
        public boolean isPasswordLongEnough() {
            return password == null || password.length() >= 8;
        }

        @Override
        public String toString() {
            return "Admin[email=%s, password=(hidden)]".formatted(email);
        }
    }
}
