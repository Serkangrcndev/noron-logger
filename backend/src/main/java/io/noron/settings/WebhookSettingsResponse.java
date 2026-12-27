package io.noron.settings;

import java.time.Instant;

public record WebhookSettingsResponse(
        boolean enabled,
        WebhookProvider provider,
        boolean configured,
        boolean encryptionKeyAvailable,
        long pendingDeliveries,
        long failedDeliveries,
        WebhookDeliveryStatus latestDeliveryStatus,
        String latestDeliveryError,
        Instant latestDeliveredAt) {
}
