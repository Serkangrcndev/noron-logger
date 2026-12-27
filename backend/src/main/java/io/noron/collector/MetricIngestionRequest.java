package io.noron.collector;

import java.time.Instant;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

public record MetricIngestionRequest(
        @NotNull @DecimalMin("0.0") @DecimalMax("100.0") Double cpuUsage,
        @NotNull @DecimalMin("0.0") @DecimalMax("100.0") Double memoryUsage,
        @NotNull @DecimalMin("0.0") @DecimalMax("100.0") Double diskUsage,
        Instant recordedAt) {
}
