package io.noron.auth;

import jakarta.validation.constraints.NotNull;

public record UpdateUserAccessRequest(
        @NotNull AuthRole role,
        @NotNull Boolean enabled) {
}
