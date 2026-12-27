CREATE TABLE alert_rules (
    rule_key VARCHAR(32) PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    threshold_value INTEGER NOT NULL,
    severity VARCHAR(16) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_alert_rules_threshold CHECK (
        threshold_value BETWEEN 1 AND 3600
        AND (rule_key = 'SERVER_OFFLINE' OR threshold_value <= 100)
        AND (rule_key <> 'SERVER_OFFLINE' OR threshold_value >= 15)
    ),
    CONSTRAINT ck_alert_rules_severity CHECK (severity IN ('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_alert_rules_key CHECK (rule_key IN ('CPU_USAGE', 'MEMORY_USAGE', 'DISK_USAGE', 'SERVER_OFFLINE'))
);

INSERT INTO alert_rules (rule_key, enabled, threshold_value, severity) VALUES
    ('CPU_USAGE', TRUE, 85, 'HIGH'),
    ('MEMORY_USAGE', TRUE, 90, 'HIGH'),
    ('DISK_USAGE', TRUE, 90, 'HIGH'),
    ('SERVER_OFFLINE', TRUE, 60, 'HIGH');

CREATE TABLE nexmon_settings (
    singleton_id SMALLINT PRIMARY KEY CHECK (singleton_id = 1),
    in_app_notifications_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    notification_min_severity VARCHAR(16) NOT NULL DEFAULT 'HIGH',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_nexmon_settings_notification_severity
        CHECK (notification_min_severity IN ('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL'))
);

INSERT INTO nexmon_settings (singleton_id, in_app_notifications_enabled, notification_min_severity)
VALUES (1, TRUE, 'HIGH');

CREATE TABLE alert_rule_state (
    state_id VARCHAR(80) PRIMARY KEY,
    rule_key VARCHAR(32) NOT NULL REFERENCES alert_rules (rule_key),
    server_id UUID NOT NULL REFERENCES servers (id) ON DELETE CASCADE,
    is_firing BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_alert_rule_state_rule_server UNIQUE (rule_key, server_id)
);

ALTER TABLE alerts
    ADD COLUMN rule_key VARCHAR(32) REFERENCES alert_rules (rule_key),
    ADD COLUMN acknowledged_by VARCHAR(64),
    ADD COLUMN resolved_by VARCHAR(64),
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

CREATE INDEX ix_alerts_rule_server_status ON alerts (rule_key, server_id, status);
