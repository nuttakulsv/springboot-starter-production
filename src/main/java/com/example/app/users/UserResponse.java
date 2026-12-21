package com.example.app.users;

import java.time.Instant;
import java.util.UUID;

/** What clients see of a user. Never includes the password hash. */
public record UserResponse(UUID id, String email, String name, Role role, Instant createdAt) {

    public static UserResponse of(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getName(), user.getRole(), user.getCreatedAt());
    }
}
