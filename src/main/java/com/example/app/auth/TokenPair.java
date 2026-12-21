package com.example.app.auth;

import io.swagger.v3.oas.annotations.media.Schema;

public record TokenPair(
        @Schema(example = "Bearer") String tokenType,
        String accessToken,

        @Schema(description = "Access token lifetime in seconds", example = "900")
        long expiresIn,

        String refreshToken) {}
