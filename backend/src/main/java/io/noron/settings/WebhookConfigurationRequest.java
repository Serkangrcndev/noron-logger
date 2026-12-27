package io.noron.settings;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record WebhookConfigurationRequest(
        @NotNull Boolean enabled,
        WebhookProvider provider,
        @Size(max = 2048) String webhookUrl,
        Boolean clearWebhookUrl) {
}
