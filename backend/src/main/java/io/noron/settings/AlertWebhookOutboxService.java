package io.noron.settings;

import java.time.Clock;

import io.noron.alerts.AlertEntity;
import io.noron.servers.ServerEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AlertWebhookOutboxService {

    private final NoronSettingsRepository settings;
    private final AlertWebhookOutboxRepository outbox;
    private final Clock clock;

    public AlertWebhookOutboxService(
            NoronSettingsRepository settings,
            AlertWebhookOutboxRepository outbox,
            Clock clock) {
        this.settings = settings;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Transactional
    public void enqueue(AlertEntity alert, WebhookAlertEvent eventType, ServerEntity server) {
        boolean enabled = settings.findById((short) 1)
                .map(NoronSettingsEntity::isWebhookEnabled)
                .orElse(false);
        if (enabled) {
            outbox.save(new AlertWebhookOutboxEntity(alert, eventType, server, clock.instant()));
        }
    }
}
