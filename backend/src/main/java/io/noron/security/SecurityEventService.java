package io.noron.security;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

@Service
public class SecurityEventService {

    private final SecurityEventRepository events;
    private final Clock clock;

    public SecurityEventService(SecurityEventRepository events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<SecurityEventResponse> list(int limit, String eventType, SecurityEventSeverity severity) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("limit 1 ile 100 arasında olmalıdır.");
        }
        String normalizedType = eventType == null || eventType.isBlank() ? null : eventType.trim().toUpperCase(java.util.Locale.ROOT);
        return events.search(normalizedType, severity, PageRequest.of(0, limit)).stream()
                .map(event -> new SecurityEventResponse(
                        event.getId(),
                        event.getOccurredAt(),
                        event.getEventType(),
                        event.getDescription(),
                        event.getSeverity(),
                        event.getSourceIp()))
                .toList();
    }

    @Transactional
    public void record(String eventType, String description, SecurityEventSeverity severity) {
        record(eventType, description, severity, null);
    }

    @Transactional
    public void record(String eventType, String description, SecurityEventSeverity severity, String sourceIp) {
        events.save(new SecurityEventEntity(
                UUID.randomUUID(),
                clock.instant(),
                eventType,
                description,
                severity,
                sourceIp));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordWebhookTestFailure(String description) {
        events.save(new SecurityEventEntity(
                UUID.randomUUID(),
                clock.instant(),
                "WEBHOOK_TEST_FAILED",
                description,
                SecurityEventSeverity.MEDIUM,
                null));
    }
}
