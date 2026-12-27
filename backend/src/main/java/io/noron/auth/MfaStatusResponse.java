package io.noron.auth;

public record MfaStatusResponse(boolean enabled, boolean required) {
}
