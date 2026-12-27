package io.noron.servers;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "servers")
public class ServerEntity {

    @Id
    private UUID id;

    @Column(name = "display_name")
    private String displayName;

    @Column(nullable = false)
    private String hostname;

    @Column(name = "ip_address")
    private String ipAddress;

    @Column(name = "operating_system")
    private String operatingSystem;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ServerStatus status;

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @Column(name = "agent_token_hash", length = 64)
    private String agentTokenHash;

    protected ServerEntity() {
    }

    public ServerEntity(
            UUID id,
            String displayName,
            String hostname,
            String ipAddress,
            String operatingSystem,
            ServerStatus status,
            Instant lastSeenAt,
            String agentTokenHash) {
        this.id = id;
        this.displayName = displayName;
        this.hostname = hostname;
        this.ipAddress = ipAddress;
        this.operatingSystem = operatingSystem;
        this.status = status;
        this.lastSeenAt = lastSeenAt;
        this.agentTokenHash = agentTokenHash;
    }

    public UUID getId() { return id; }
    public String getDisplayName() { return displayName; }
    public String getHostname() { return hostname; }
    public String getIpAddress() { return ipAddress; }
    public String getOperatingSystem() { return operatingSystem; }
    public ServerStatus getStatus() { return status; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public String getAgentTokenHash() { return agentTokenHash; }

    public void markOnline(Instant lastSeenAt) {
        this.status = ServerStatus.ONLINE;
        this.lastSeenAt = lastSeenAt;
    }

    public void markOffline() {
        this.status = ServerStatus.OFFLINE;
    }

    public void rotateAgentToken(String agentTokenHash) {
        this.agentTokenHash = agentTokenHash;
        this.status = ServerStatus.OFFLINE;
        this.lastSeenAt = null;
    }
}
