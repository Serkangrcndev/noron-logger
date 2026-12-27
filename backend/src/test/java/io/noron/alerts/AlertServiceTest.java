package io.noron.alerts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import io.noron.security.SecurityEventSeverity;
import io.noron.security.SecurityEventService;
import io.noron.settings.AlertWebhookOutboxService;
import io.noron.settings.WebhookAlertEvent;
import io.noron.servers.ServerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AlertServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-27T07:00:00Z");

    @Mock
    private AlertRepository alerts;

    @Mock
    private ServerRepository servers;

    @Mock
    private SecurityEventService securityEvents;

    @Mock
    private AlertWebhookOutboxService webhookOutbox;

    private AlertService service;

    @BeforeEach
    void setUp() {
        service = new AlertService(alerts, servers, securityEvents, webhookOutbox, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void recordsAcknowledgementAndManualResolutionWithTheActingUser() {
        UUID id = UUID.randomUUID();
        AlertEntity alert = new AlertEntity(
                id,
                "CPU high",
                "CPU usage exceeded threshold.",
                AlertSeverity.HIGH,
                AlertStatus.ACTIVE,
                null,
                AlertRuleKey.CPU_USAGE,
                NOW.minusSeconds(5),
                NOW.minusSeconds(5));
        when(alerts.findByIdForUpdate(id)).thenReturn(Optional.of(alert));

        AlertResponse acknowledged = service.acknowledge(id, "operator");
        AlertResponse resolved = service.resolve(id, "operator");

        assertEquals(AlertStatus.ACKNOWLEDGED, acknowledged.status());
        assertEquals("operator", acknowledged.acknowledgedBy());
        assertEquals(AlertStatus.RESOLVED, resolved.status());
        assertEquals("operator", resolved.resolvedBy());
        assertEquals(NOW, resolved.updatedAt());
        verify(securityEvents).record(
                "ALERT_ACKNOWLEDGED",
                "operator alarmı onayladı: CPU high",
                SecurityEventSeverity.INFO);
        verify(securityEvents).record(
                "ALERT_RESOLVED",
                "operator alarmı çözüldü olarak işaretledi: CPU high",
                SecurityEventSeverity.INFO);
        verify(webhookOutbox).enqueue(alert, WebhookAlertEvent.ACKNOWLEDGED, null);
        verify(webhookOutbox).enqueue(alert, WebhookAlertEvent.RESOLVED, null);
    }
}
