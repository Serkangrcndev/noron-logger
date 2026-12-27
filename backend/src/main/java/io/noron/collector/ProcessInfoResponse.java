package io.noron.collector;

import java.time.Instant;
import java.util.UUID;

public record ProcessInfoResponse(
        UUID serverId,
        String hostname,
        long processId,
        String processName,
        double cpuUsage,
        long memoryBytes,
        Instant startedAt,
        Instant capturedAt) {
}
