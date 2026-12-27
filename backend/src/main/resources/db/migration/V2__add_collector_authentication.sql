ALTER TABLE servers
    ADD COLUMN agent_token_hash VARCHAR(64);

CREATE UNIQUE INDEX uq_servers_agent_token_hash
    ON servers (agent_token_hash)
    WHERE agent_token_hash IS NOT NULL;
