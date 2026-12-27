package io.noron.security;

import java.time.Instant;
import java.util.UUID;

public record SecurityEventResponse(
        UUID id,
        Instant occurredAt,
        String eventType,
        String description,
        SecurityEventSeverity severity,
        String sourceIp) {
}
