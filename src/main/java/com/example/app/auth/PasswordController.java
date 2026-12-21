package com.example.app.auth;

import com.example.app.security.CurrentUserId;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Lives in auth because it signs every device out; the URL sits with the rest of /v1/users/me. */
@Tag(name = "users")
@SecurityRequirement(name = "bearer")
@RestController
public class PasswordController {

    private final AuthService auth;

    public PasswordController(AuthService auth) {
        this.auth = auth;
    }

    /** Every other device is signed out, including its access tokens. The caller gets a new sign-in. */
    @PostMapping("/v1/users/me/password")
    public TokenPair changePassword(@CurrentUserId UUID userId, @Valid @RequestBody ChangePasswordRequest body) {
        return auth.changePassword(userId, body.currentPassword(), body.newPassword());
    }

    public record ChangePasswordRequest(
            @NotNull @Size(min = 1, max = 256) String currentPassword,

            @NotNull @Size(min = 8, max = 256) @Schema(example = "another-horse-battery")
            String newPassword) {}
}
