package com.example.app.users;

import com.example.app.common.ApiException;
import com.example.app.common.PageResponse;
import com.example.app.security.CurrentUserId;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "users")
@SecurityRequirement(name = "bearer")
@RestController
@RequestMapping("/v1/users")
public class UsersController {

    private final UserService users;

    public UsersController(UserService users) {
        this.users = users;
    }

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

    private static ApiException gone() {
        return ApiException.notFound("User no longer exists");
    }

    public record UpdateMeRequest(
            @NotBlank
            @Size(max = 100)
            @Pattern(regexp = "\\P{Cc}*", message = "must not contain control characters")
            @Schema(example = "สมชาย ใจดี")
            String name) {

        public UpdateMeRequest {
            name = name == null ? null : name.strip();
        }
    }

    public record ListUsersQuery(
            @Min(1) @Max(1_000_000) @Schema(defaultValue = "1")
            Integer page,

            @Min(1) @Max(100) @Schema(defaultValue = "20") Integer limit) {

        public ListUsersQuery {
            page = page == null ? 1 : page;
            limit = limit == null ? 20 : limit;
        }
    }
}
