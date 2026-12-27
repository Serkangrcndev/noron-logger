package io.noron.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.UUID;

import io.noron.alerts.AlertEntity;
import io.noron.alerts.AlertRuleKey;
import io.noron.alerts.AlertSeverity;
import io.noron.alerts.AlertStatus;
import org.junit.jupiter.api.Test;

class AlertWebhookOutboxEntityTest {

    @Test
    void retriesWithBackoffAndStopsAfterFiveAttempts() {
        Instant now = Instant.parse("2026-12-27T07:00:00Z");
        AlertEntity alert = new AlertEntity(
                UUID.randomUUID(),
                "CPU high",
                "Usage exceeded the threshold.",
                AlertSeverity.HIGH,
                AlertStatus.ACTIVE,
                null,
                AlertRuleKey.CPU_USAGE,
                now,
                now);
        AlertWebhookOutboxEntity event = new AlertWebhookOutboxEntity(alert, WebhookAlertEvent.OPENED, null, now);

        event.markFailed("TIMEOUT", now);
        assertEquals(1, event.getAttemptCount());
        assertEquals(now.plusSeconds(30), event.getNextAttemptAt());
        assertEquals(WebhookDeliveryStatus.PENDING, event.getDeliveryStatus());

        for (int attempt = 2; attempt <= 5; attempt++) {
            event.markFailed("TIMEOUT", now);
        }

        assertEquals(5, event.getAttemptCount());
        assertEquals(WebhookDeliveryStatus.FAILED, event.getDeliveryStatus());
    }
}
