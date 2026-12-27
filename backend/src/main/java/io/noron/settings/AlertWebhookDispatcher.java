package io.noron.settings;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AlertWebhookDispatcher {

    private static final Logger logger = LoggerFactory.getLogger(AlertWebhookDispatcher.class);

    private final AlertWebhookOutboxRepository outbox;
    private final NoronSettingsRepository settings;
    private final WebhookSecretCipher secretCipher;
    private final WebhookDeliveryClient deliveryClient;
    private final Clock clock;

    public AlertWebhookDispatcher(
            AlertWebhookOutboxRepository outbox,
            NoronSettingsRepository settings,
            WebhookSecretCipher secretCipher,
            WebhookDeliveryClient deliveryClient,
            Clock clock) {
        this.outbox = outbox;
        this.settings = settings;
        this.secretCipher = secretCipher;
        this.deliveryClient = deliveryClient;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${noron.webhook.dispatch-ms:5000}")
    @Transactional
    public void dispatchNext() {
        var event = outbox.lockNextDue(clock.instant()).orElse(null);
        if (event == null) {
            return;
        }

        var configuration = settings.findById((short) 1).orElse(null);
        if (configuration == null || !configuration.isWebhookEnabled()) {
            event.markSuppressed();
            return;
        }
        if (!secretCipher.isConfigured()) {
            recordFailure(event, "ENCRYPTION_KEY_UNAVAILABLE");
            return;
        }

        try {
            String webhookUrl = secretCipher.decrypt(configuration.getWebhookUrlEncrypted());
            deliveryClient.sendAlert(configuration.getWebhookProvider(), webhookUrl, event);
            event.markDelivered(clock.instant());
        } catch (WebhookDeliveryException exception) {
            recordFailure(event, exception.getErrorCode());
        } catch (IllegalStateException exception) {
            recordFailure(event, "CONFIGURATION_UNAVAILABLE");
        }
    }

    private void recordFailure(AlertWebhookOutboxEntity event, String errorCode) {
        event.markFailed(errorCode, clock.instant());
        logger.warn(
                "Webhook alert delivery {} failed with {} (attempt {}).",
                event.getId(),
                errorCode,
                event.getAttemptCount());
    }
}
