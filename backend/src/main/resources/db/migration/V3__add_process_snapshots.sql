CREATE TABLE server_processes (
    server_id UUID NOT NULL REFERENCES servers (id) ON DELETE CASCADE,
    process_id BIGINT NOT NULL CHECK (process_id > 0),
    process_name VARCHAR(255) NOT NULL,
    cpu_usage DOUBLE PRECISION NOT NULL CHECK (cpu_usage BETWEEN 0 AND 100),
    memory_bytes BIGINT NOT NULL CHECK (memory_bytes >= 0),
    started_at TIMESTAMPTZ,
    captured_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (server_id, process_id)
);

CREATE INDEX ix_server_processes_captured ON server_processes (captured_at DESC);
CREATE INDEX ix_server_processes_name ON server_processes (lower(process_name));
