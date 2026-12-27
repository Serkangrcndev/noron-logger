package io.noron.collector;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterServerRequest(
        @NotBlank @Size(max = 255) String hostname,
        @Size(max = 160) String displayName,
        @Size(max = 64) String ipAddress,
        @Size(max = 120) String operatingSystem) {
}
