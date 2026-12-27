package io.noron.auth;

import java.time.Instant;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String username,
        String displayName,
        AuthRole role,
        boolean enabled,
        boolean mfaEnabled,
        Instant createdAt) {
}
