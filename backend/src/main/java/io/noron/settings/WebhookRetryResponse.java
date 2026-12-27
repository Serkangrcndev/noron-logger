package io.noron.settings;

public record WebhookRetryResponse(int retriedCount, String message) {
}
