ALTER TABLE nexmon_settings
    ADD COLUMN webhook_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN webhook_provider VARCHAR(16),
    ADD COLUMN webhook_url_encrypted TEXT,
    ADD CONSTRAINT ck_nexmon_settings_webhook_provider
        CHECK (webhook_provider IS NULL OR webhook_provider IN ('DISCORD', 'SLACK')),
    ADD CONSTRAINT ck_nexmon_settings_webhook_configuration
        CHECK (
            webhook_enabled = FALSE
            OR (webhook_provider IS NOT NULL AND webhook_url_encrypted IS NOT NULL)
        );

CREATE TABLE alert_webhook_outbox (
    id UUID PRIMARY KEY,
    event_type VARCHAR(24) NOT NULL,
    alert_title VARCHAR(255) NOT NULL,
    alert_description TEXT,
    severity VARCHAR(16) NOT NULL,
    server_display_name VARCHAR(255),
    hostname VARCHAR(255),
    occurred_at TIMESTAMPTZ NOT NULL,
    delivery_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    delivered_at TIMESTAMPTZ,
    last_error VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_alert_webhook_event_type
        CHECK (event_type IN ('OPENED', 'ACKNOWLEDGED', 'RESOLVED')),
    CONSTRAINT ck_alert_webhook_severity
        CHECK (severity IN ('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_alert_webhook_delivery_status
        CHECK (delivery_status IN ('PENDING', 'DELIVERED', 'FAILED', 'SUPPRESSED')),
    CONSTRAINT ck_alert_webhook_attempt_count
        CHECK (attempt_count BETWEEN 0 AND 5)
);

CREATE INDEX ix_alert_webhook_outbox_pending
    ON alert_webhook_outbox (next_attempt_at, created_at)
    WHERE delivery_status = 'PENDING';
