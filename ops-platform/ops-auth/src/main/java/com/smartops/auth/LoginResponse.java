package com.smartops.auth;

public record LoginResponse(
        String token,
        long expiresAt,
        AuthenticatedProfile profile
) {
}
