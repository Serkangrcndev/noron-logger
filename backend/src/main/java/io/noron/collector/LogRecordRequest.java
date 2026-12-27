package io.noron.collector;

import java.time.Instant;

import io.noron.logs.LogLevel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record LogRecordRequest(
        @NotNull LogLevel level,
        @NotBlank @Size(max = 16_384) String message,
        @Size(max = 180) String serviceName,
        Instant occurredAt,
        @Size(max = 180) String source) {
}
