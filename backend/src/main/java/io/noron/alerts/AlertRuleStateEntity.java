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
@Table(name = "alert_rule_state")
public class AlertRuleStateEntity {

    @Id
    @Column(name = "state_id", length = 80)
    private String id;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_key", nullable = false, length = 32)
    private AlertRuleKey ruleKey;

    @Column(name = "server_id", nullable = false)
    private UUID serverId;

    @Column(name = "is_firing", nullable = false)
    private boolean firing;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AlertRuleStateEntity() {
    }

    public AlertRuleStateEntity(String id, AlertRuleKey ruleKey, UUID serverId, boolean firing, Instant updatedAt) {
        this.id = id;
        this.ruleKey = ruleKey;
        this.serverId = serverId;
        this.firing = firing;
        this.updatedAt = updatedAt;
    }

    public void setFiring(boolean firing, Instant updatedAt) {
        this.firing = firing;
        this.updatedAt = updatedAt;
    }

    public String getId() { return id; }
    public AlertRuleKey getRuleKey() { return ruleKey; }
    public UUID getServerId() { return serverId; }
    public boolean isFiring() { return firing; }
}
