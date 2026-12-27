package io.noron.settings;

import java.time.Instant;
import java.util.UUID;

import io.noron.alerts.AlertEntity;
import io.noron.servers.ServerEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "alert_webhook_outbox")
public class AlertWebhookOutboxEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 24)
    private WebhookAlertEvent eventType;

    @Column(name = "alert_title", nullable = false, length = 255)
    private String alertTitle;

    @Column(name = "alert_description", columnDefinition = "text")
    private String alertDescription;

    @Column(nullable = false, length = 16)
    private String severity;

    @Column(name = "server_display_name", length = 255)
    private String serverDisplayName;

    @Column(length = 255)
    private String hostname;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", nullable = false, length = 16)
    private WebhookDeliveryStatus deliveryStatus;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "last_error", length = 64)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AlertWebhookOutboxEntity() {
    }

    public AlertWebhookOutboxEntity(
            AlertEntity alert,
            WebhookAlertEvent eventType,
            ServerEntity server,
            Instant now) {
        this.id = UUID.randomUUID();
        this.eventType = eventType;
        this.alertTitle = alert.getTitle();
        this.alertDescription = alert.getDescription();
        this.severity = alert.getSeverity().name();
        this.serverDisplayName = server == null ? null : server.getDisplayName();
        this.hostname = server == null ? null : server.getHostname();
        this.occurredAt = alert.getOccurredAt();
        this.deliveryStatus = WebhookDeliveryStatus.PENDING;
        this.attemptCount = 0;
        this.nextAttemptAt = now;
        this.createdAt = now;
    }

    public void markDelivered(Instant now) {
        deliveryStatus = WebhookDeliveryStatus.DELIVERED;
        deliveredAt = now;
        lastError = null;
    }

    public void markSuppressed() {
        deliveryStatus = WebhookDeliveryStatus.SUPPRESSED;
    }

    public void markFailed(String errorCode, Instant now) {
        attemptCount++;
        lastError = errorCode;
        if (attemptCount >= 5) {
            deliveryStatus = WebhookDeliveryStatus.FAILED;
            return;
        }
        long delaySeconds = Math.min(900, 30L << (attemptCount - 1));
        nextAttemptAt = now.plusSeconds(delaySeconds);
    }

    public UUID getId() { return id; }
    public WebhookAlertEvent getEventType() { return eventType; }
    public String getAlertTitle() { return alertTitle; }
    public String getAlertDescription() { return alertDescription; }
    public String getSeverity() { return severity; }
    public String getServerDisplayName() { return serverDisplayName; }
    public String getHostname() { return hostname; }
    public Instant getOccurredAt() { return occurredAt; }
    public WebhookDeliveryStatus getDeliveryStatus() { return deliveryStatus; }
    public int getAttemptCount() { return attemptCount; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public String getLastError() { return lastError; }
    public Instant getCreatedAt() { return createdAt; }
}
