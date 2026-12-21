package com.example.app.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "auth")
@RestController
@RequestMapping("/v1/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public TokenPair register(@Valid @RequestBody RegisterRequest body) {
        return auth.register(body.email(), body.password(), body.name());
    }

    @PostMapping("/login")
    public TokenPair login(@Valid @RequestBody LoginRequest body) {
        return auth.login(body.email(), body.password());
    }

    @PostMapping("/refresh")
    public TokenPair refresh(@Valid @RequestBody RefreshRequest body) {
        return auth.refresh(body.refreshToken());
    }

    /** Revokes every refresh token from the same sign-in. */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshRequest body) {
        auth.logout(body.refreshToken());
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) @Schema(example = "somchai@example.com")
            String email,

            @NotNull @Size(min = 8, max = 256) @Schema(example = "correct-horse-battery")
            String password,

            @NotBlank
            @Size(max = 100)
            @Pattern(regexp = "\\P{Cc}*", message = "must not contain control characters")
            @Schema(example = "Somchai")
            String name) {

        public RegisterRequest {
            email = normalizeEmail(email);
            name = name == null ? null : name.strip();
        }
    }

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotNull @Size(min = 1, max = 256) String password) {

        public LoginRequest {
            email = normalizeEmail(email);
        }
    }

    public record RefreshRequest(@NotBlank @Size(max = 512) String refreshToken) {}

    private static String normalizeEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }
}
