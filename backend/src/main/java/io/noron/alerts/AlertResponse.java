package io.noron.alerts;

import java.time.Instant;
import java.util.UUID;

public record AlertResponse(
        UUID id,
        String title,
        String description,
        AlertSeverity severity,
        AlertStatus status,
        String serverName,
        String hostname,
        Instant occurredAt,
        String ruleKey,
        String acknowledgedBy,
        String resolvedBy,
        Instant updatedAt) {
}
