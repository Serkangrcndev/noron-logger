package io.noron.dashboard;

import java.time.Instant;

public record MetricPointResponse(
        Instant recordedAt,
        double cpuUsage,
        double memoryUsage,
        double diskUsage) {
}
