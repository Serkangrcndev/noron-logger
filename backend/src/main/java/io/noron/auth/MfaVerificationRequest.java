package io.noron.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record MfaVerificationRequest(
        @NotBlank @Size(min = 6, max = 32) String code) {
}
