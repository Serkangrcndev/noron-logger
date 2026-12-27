package io.noron.alerts;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "alert_rules")
public class AlertRuleEntity {

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "rule_key", length = 32)
    private AlertRuleKey ruleKey;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "threshold_value", nullable = false)
    private int thresholdValue;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AlertSeverity severity;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AlertRuleEntity() {
    }

    public AlertRuleEntity(AlertRuleKey ruleKey, boolean enabled, int thresholdValue, AlertSeverity severity, Instant updatedAt) {
        this.ruleKey = ruleKey;
        this.enabled = enabled;
        this.thresholdValue = thresholdValue;
        this.severity = severity;
        this.updatedAt = updatedAt;
    }

    public void update(boolean enabled, int thresholdValue, AlertSeverity severity, Instant updatedAt) {
        this.enabled = enabled;
        this.thresholdValue = thresholdValue;
        this.severity = severity;
        this.updatedAt = updatedAt;
    }

    public AlertRuleKey getRuleKey() { return ruleKey; }
    public boolean isEnabled() { return enabled; }
    public int getThresholdValue() { return thresholdValue; }
    public AlertSeverity getSeverity() { return severity; }
    public Instant getUpdatedAt() { return updatedAt; }
}
