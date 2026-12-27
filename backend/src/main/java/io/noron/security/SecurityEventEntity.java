package io.noron.security;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "security_events")
public class SecurityEventEntity {

    @Id
    private UUID id;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SecurityEventSeverity severity;

    @Column(name = "source_ip")
    private String sourceIp;

    protected SecurityEventEntity() {
    }

    public SecurityEventEntity(
            UUID id,
            Instant occurredAt,
            String eventType,
            String description,
            SecurityEventSeverity severity,
            String sourceIp) {
        this.id = id;
        this.occurredAt = occurredAt;
        this.eventType = eventType;
        this.description = description;
        this.severity = severity;
        this.sourceIp = sourceIp;
    }

    public UUID getId() { return id; }
    public Instant getOccurredAt() { return occurredAt; }
    public String getEventType() { return eventType; }
    public String getDescription() { return description; }
    public SecurityEventSeverity getSeverity() { return severity; }
    public String getSourceIp() { return sourceIp; }
}
