package com.example.app.auth;

import com.example.app.common.ApiException;
import com.example.app.config.AppProperties;
import com.example.app.users.Role;
import com.example.app.users.User;
import com.example.app.users.UserService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Short-lived JWT access tokens plus single-use refresh tokens. Presenting a refresh token that was
 * already used means someone kept a copy, so every token from that sign-in is revoked (RFC 9700,
 * section 4.14.2). Other sign-ins of the same user keep working.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserService users;
    private final RefreshTokenRepository tokens;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwt;
    private final AppProperties.Jwt config;
    // Checked against when the email is unknown, so both paths take the same time.
    private final String dummyHash;
    // Prometheus: auth_login_failures_total, auth_refresh_reuse_total. Alert on the second one.
    private final Counter loginFailures;
    private final Counter refreshReuse;

    public AuthService(
            UserService users,
            RefreshTokenRepository tokens,
            PasswordEncoder passwords,
            JwtEncoder jwt,
            AppProperties props,
            MeterRegistry meters) {
        this.users = users;
        this.tokens = tokens;
        this.passwords = passwords;
        this.jwt = jwt;
        this.config = props.jwt();
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
        this.loginFailures = Counter.builder("auth.login.failures")
                .description("Logins rejected for a wrong email or password")
                .register(meters);
        this.refreshReuse = Counter.builder("auth.refresh.reuse")
                .description("Refresh tokens presented twice; each one revoked a sign-in")
                .register(meters);
    }

    @Transactional
    public TokenPair register(String email, String password, String name) {
        User user = users.create(email, name, passwords.encode(password), Role.USER)
                .orElseThrow(
                        () -> new ApiException(HttpStatus.CONFLICT, "AUTH_EMAIL_TAKEN", "Email is already registered"));
        return issue(user, UUID.randomUUID());
    }

    public TokenPair login(String email, String password) {
        Optional<User> user = users.findByEmail(email);
        boolean matches =
                passwords.matches(password, user.map(User::getPasswordHash).orElse(dummyHash));
        if (user.isEmpty() || !matches) {
            loginFailures.increment();
            throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_INVALID_CREDENTIALS", "Invalid email or password");
        }
        return issue(user.get(), UUID.randomUUID());
    }

    /** Revocations must survive the 401 that follows them, hence noRollbackFor. */
    @Transactional(noRollbackFor = ApiException.class)
    public TokenPair refresh(String refreshToken) {
        RefreshToken stored = tokens.findByTokenHash(sha256(refreshToken))
                .orElseThrow(() -> unauthorized("AUTH_REFRESH_INVALID", "Unknown refresh token"));
        tokens.lockUser(stored.getUserId());
        Instant now = Instant.now();
        if (stored.getRevokedAt() != null) {
            throw reused(stored);
        }
        if (!stored.getExpiresAt().isAfter(now)) {
            throw unauthorized("AUTH_REFRESH_EXPIRED", "Refresh token expired");
        }
        if (tokens.claim(stored.getId(), now) == 0) {
            if (!tokens.existsById(stored.getId())) { // a password change deleted it while we waited
                throw unauthorized("AUTH_REFRESH_INVALID", "Unknown refresh token");
            }
            throw reused(stored);
        }
        User user = users.findById(stored.getUserId())
                .orElseThrow(() -> unauthorized("AUTH_INVALID_CREDENTIALS", "Invalid email or password"));
        return issue(user, stored.getFamilyId());
    }

    @Transactional
    public void logout(String refreshToken) {
        tokens.findByTokenHash(sha256(refreshToken)).ifPresent(stored -> {
            tokens.lockUser(stored.getUserId());
            tokens.revokeFamily(stored.getFamilyId(), Instant.now());
        });
    }

    /**
     * Signs out every device: deletes all refresh tokens of the user (so they answer AUTH_REFRESH_INVALID,
     * not a false reuse alarm) and bumps the token version, which invalidates every earlier access token.
     * The caller gets a fresh sign-in.
     */
    @Transactional
    public TokenPair changePassword(UUID userId, String currentPassword, String newPassword) {
        tokens.lockUser(userId);
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("User no longer exists"));
        if (!passwords.matches(currentPassword, user.getPasswordHash())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "AUTH_INVALID_CREDENTIALS", "Current password is incorrect");
        }
        user.changePassword(passwords.encode(newPassword));
        tokens.deleteAllOfUser(userId);
        return issue(user, UUID.randomUUID());
    }

    private ApiException reused(RefreshToken stored) {
        tokens.revokeFamily(stored.getFamilyId(), Instant.now());
        refreshReuse.increment();
        log.warn(
                "Refresh token reuse detected, session family revoked (userId={}, familyId={})",
                stored.getUserId(),
                stored.getFamilyId());
        return unauthorized(
                "AUTH_REFRESH_REUSED",
                "Refresh token was already used. All sessions from this sign-in have been revoked.");
    }

    private TokenPair issue(User user, UUID familyId) {
        Instant now = Instant.now();
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(random);

        tokens.deleteExpired(user.getId(), now);
        tokens.save(new RefreshToken(user.getId(), familyId, sha256(refreshToken), now.plus(config.refreshTokenTtl())));

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(user.getId().toString())
                .claim("role", user.getRole().value())
                .claim("ver", user.getTokenVersion())
                .issuedAt(now)
                .expiresAt(now.plus(config.accessTokenTtl()))
                .build();
        String accessToken = jwt.encode(JwtEncoderParameters.from(
                        JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new TokenPair("Bearer", accessToken, config.accessTokenTtl().toSeconds(), refreshToken);
    }

    private static ApiException unauthorized(String errorCode, String detail) {
        return new ApiException(HttpStatus.UNAUTHORIZED, errorCode, detail);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
