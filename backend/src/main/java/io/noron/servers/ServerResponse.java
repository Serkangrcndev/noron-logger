package io.noron.servers;

import java.time.Instant;
import java.util.UUID;

public record ServerResponse(
        UUID id,
        String displayName,
        String hostname,
        String ipAddress,
        String operatingSystem,
        ServerStatus status,
        Double cpuUsage,
        Double memoryUsage,
        Double diskUsage,
        Instant lastSeenAt) {
}
