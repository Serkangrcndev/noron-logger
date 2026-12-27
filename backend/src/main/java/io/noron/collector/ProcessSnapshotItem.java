package io.noron.collector;

import java.time.Instant;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record ProcessSnapshotItem(
        @Positive long processId,
        @NotBlank @Size(max = 255) String processName,
        @DecimalMin("0.0") @DecimalMax("100.0") double cpuUsage,
        @PositiveOrZero long memoryBytes,
        Instant startedAt) {
}
