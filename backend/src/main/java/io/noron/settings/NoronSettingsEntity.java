package io.noron.settings;

import java.time.Instant;

import io.noron.alerts.AlertSeverity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "nexmon_settings")
public class NoronSettingsEntity {

    @Id
    @Column(name = "singleton_id")
    private short singletonId;

    @Column(name = "in_app_notifications_enabled", nullable = false)
    private boolean inAppNotificationsEnabled;

    @Enumerated(EnumType.STRING)
    @Column(name = "notification_min_severity", nullable = false, length = 16)
    private AlertSeverity notificationMinimumSeverity;

    @Column(name = "webhook_enabled", nullable = false)
    private boolean webhookEnabled;

    @Enumerated(EnumType.STRING)
    @Column(name = "webhook_provider", length = 16)
    private WebhookProvider webhookProvider;

    @Column(name = "webhook_url_encrypted", columnDefinition = "text")
    private String webhookUrlEncrypted;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected NoronSettingsEntity() {
    }

    public void updateNotifications(boolean enabled, AlertSeverity minimumSeverity, Instant updatedAt) {
        this.inAppNotificationsEnabled = enabled;
        this.notificationMinimumSeverity = minimumSeverity;
        this.updatedAt = updatedAt;
    }

    public void updateWebhook(boolean enabled, WebhookProvider provider, String encryptedUrl, Instant updatedAt) {
        this.webhookEnabled = enabled;
        this.webhookProvider = provider;
        this.webhookUrlEncrypted = encryptedUrl;
        this.updatedAt = updatedAt;
    }

    public short getSingletonId() { return singletonId; }
    public boolean isInAppNotificationsEnabled() { return inAppNotificationsEnabled; }
    public AlertSeverity getNotificationMinimumSeverity() { return notificationMinimumSeverity; }
    public boolean isWebhookEnabled() { return webhookEnabled; }
    public WebhookProvider getWebhookProvider() { return webhookProvider; }
    public String getWebhookUrlEncrypted() { return webhookUrlEncrypted; }
    public Instant getUpdatedAt() { return updatedAt; }
}
