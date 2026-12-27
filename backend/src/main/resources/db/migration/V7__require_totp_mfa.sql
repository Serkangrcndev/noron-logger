ALTER TABLE users
    ADD COLUMN totp_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN totp_secret_encrypted VARCHAR(512),
    ADD COLUMN totp_recovery_code_hashes TEXT;
