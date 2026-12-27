package io.noron.alerts;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "alerts")
public class AlertEntity {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String title;

    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertSeverity severity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertStatus status;

    @Column(name = "server_id")
    private UUID serverId;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_key", length = 32)
    private AlertRuleKey ruleKey;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "acknowledged_by", length = 64)
    private String acknowledgedBy;

    @Column(name = "resolved_by", length = 64)
    private String resolvedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AlertEntity() {
    }

    public AlertEntity(
            UUID id,
            String title,
            String description,
            AlertSeverity severity,
            AlertStatus status,
            UUID serverId,
            AlertRuleKey ruleKey,
            Instant occurredAt,
            Instant updatedAt) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.severity = severity;
        this.status = status;
        this.serverId = serverId;
        this.ruleKey = ruleKey;
        this.occurredAt = occurredAt;
        this.updatedAt = updatedAt;
    }

    public boolean acknowledge(String username, Instant now) {
        if (status != AlertStatus.ACTIVE) return false;
        status = AlertStatus.ACKNOWLEDGED;
        acknowledgedBy = username;
        updatedAt = now;
        return true;
    }

    public boolean resolve(String username, Instant now) {
        if (status == AlertStatus.RESOLVED) return false;
        status = AlertStatus.RESOLVED;
        resolvedBy = username;
        updatedAt = now;
        return true;
    }

    public UUID getId() { return id; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public AlertSeverity getSeverity() { return severity; }
    public AlertStatus getStatus() { return status; }
    public UUID getServerId() { return serverId; }
    public AlertRuleKey getRuleKey() { return ruleKey; }
    public Instant getOccurredAt() { return occurredAt; }
    public String getAcknowledgedBy() { return acknowledgedBy; }
    public String getResolvedBy() { return resolvedBy; }
    public Instant getUpdatedAt() { return updatedAt; }
}
