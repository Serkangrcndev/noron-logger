CREATE TABLE servers (
    id UUID PRIMARY KEY,
    display_name VARCHAR(160),
    hostname VARCHAR(255) NOT NULL,
    ip_address VARCHAR(64),
    operating_system VARCHAR(120),
    status VARCHAR(16) NOT NULL,
    last_seen_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_servers_hostname UNIQUE (hostname),
    CONSTRAINT ck_servers_status CHECK (status IN ('ONLINE', 'OFFLINE'))
);

CREATE INDEX ix_servers_status ON servers (status);
CREATE INDEX ix_servers_last_seen ON servers (last_seen_at DESC);

CREATE TABLE metric_samples (
    id UUID PRIMARY KEY,
    server_id UUID NOT NULL REFERENCES servers (id) ON DELETE CASCADE,
    cpu_usage DOUBLE PRECISION NOT NULL CHECK (cpu_usage BETWEEN 0 AND 100),
    memory_usage DOUBLE PRECISION NOT NULL CHECK (memory_usage BETWEEN 0 AND 100),
    disk_usage DOUBLE PRECISION NOT NULL CHECK (disk_usage BETWEEN 0 AND 100),
    recorded_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_metric_samples_server_recorded ON metric_samples (server_id, recorded_at DESC);
CREATE INDEX ix_metric_samples_recorded ON metric_samples (recorded_at DESC);

CREATE TABLE alerts (
    id UUID PRIMARY KEY,
    title VARCHAR(240) NOT NULL,
    description TEXT,
    severity VARCHAR(16) NOT NULL,
    status VARCHAR(20) NOT NULL,
    server_id UUID REFERENCES servers (id) ON DELETE SET NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_alerts_severity CHECK (severity IN ('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_alerts_status CHECK (status IN ('ACTIVE', 'ACKNOWLEDGED', 'RESOLVED'))
);

CREATE INDEX ix_alerts_status_occurred ON alerts (status, occurred_at DESC);
CREATE INDEX ix_alerts_server_occurred ON alerts (server_id, occurred_at DESC);

CREATE TABLE log_entries (
    id UUID PRIMARY KEY,
    occurred_at TIMESTAMPTZ NOT NULL,
    level VARCHAR(12) NOT NULL,
    source VARCHAR(180),
    service_name VARCHAR(180),
    server_id UUID REFERENCES servers (id) ON DELETE SET NULL,
    hostname VARCHAR(255),
    message TEXT NOT NULL,
    exception TEXT,
    stack_trace TEXT,
    ip_address VARCHAR(64),
    environment VARCHAR(80),
    correlation_id VARCHAR(128),
    trace_id VARCHAR(128),
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    CONSTRAINT ck_log_entries_level CHECK (level IN ('DEBUG', 'INFO', 'WARN', 'ERROR', 'FATAL'))
);

CREATE INDEX ix_log_entries_occurred ON log_entries (occurred_at DESC);
CREATE INDEX ix_log_entries_level_occurred ON log_entries (level, occurred_at DESC);
CREATE INDEX ix_log_entries_server_occurred ON log_entries (server_id, occurred_at DESC);
CREATE INDEX ix_log_entries_correlation ON log_entries (correlation_id) WHERE correlation_id IS NOT NULL;

CREATE TABLE security_events (
    id UUID PRIMARY KEY,
    occurred_at TIMESTAMPTZ NOT NULL,
    event_type VARCHAR(120) NOT NULL,
    description TEXT,
    severity VARCHAR(16) NOT NULL,
    source_ip VARCHAR(64),
    server_id UUID REFERENCES servers (id) ON DELETE SET NULL,
    CONSTRAINT ck_security_events_severity CHECK (severity IN ('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL'))
);

CREATE INDEX ix_security_events_occurred ON security_events (occurred_at DESC);
CREATE INDEX ix_security_events_source_ip ON security_events (source_ip, occurred_at DESC);
