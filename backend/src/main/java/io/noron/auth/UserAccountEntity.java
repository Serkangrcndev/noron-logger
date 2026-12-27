package io.noron.auth;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
public class UserAccountEntity {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 64)
    private String username;

    @Column(name = "display_name", nullable = false, length = 120)
    private String displayName;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AuthRole role;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "totp_enabled", nullable = false)
    private boolean totpEnabled;

    @Column(name = "totp_secret_encrypted", length = 512)
    private String totpSecretEncrypted;

    @Column(name = "totp_recovery_code_hashes", columnDefinition = "TEXT")
    private String totpRecoveryCodeHashes;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected UserAccountEntity() {
    }

    public UserAccountEntity(
            UUID id,
            String username,
            String displayName,
            String passwordHash,
            AuthRole role,
            boolean enabled,
            Instant createdAt) {
        this.id = id;
        this.username = username;
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.role = role;
        this.enabled = enabled;
        this.createdAt = createdAt;
    }

    public void updateAccess(AuthRole role, boolean enabled) {
        this.role = role;
        this.enabled = enabled;
    }

    public void updatePasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public void enableTotp(String secretEncrypted, String recoveryCodeHashes) {
        this.totpSecretEncrypted = secretEncrypted;
        this.totpRecoveryCodeHashes = recoveryCodeHashes;
        this.totpEnabled = true;
    }

    public void updateTotpRecoveryCodeHashes(String recoveryCodeHashes) {
        this.totpRecoveryCodeHashes = recoveryCodeHashes;
    }

    public void resetTotp() {
        this.totpEnabled = false;
        this.totpSecretEncrypted = null;
        this.totpRecoveryCodeHashes = null;
    }

    public UUID getId() { return id; }
    public String getUsername() { return username; }
    public String getDisplayName() { return displayName; }
    public String getPasswordHash() { return passwordHash; }
    public AuthRole getRole() { return role; }
    public boolean isEnabled() { return enabled; }
    public boolean isTotpEnabled() { return totpEnabled; }
    public String getTotpSecretEncrypted() { return totpSecretEncrypted; }
    public String getTotpRecoveryCodeHashes() { return totpRecoveryCodeHashes; }
    public Instant getCreatedAt() { return createdAt; }
}
