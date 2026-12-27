package io.noron.settings;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

@Component
public class WebhookDeliveryClient {

    private static final int MAX_MESSAGE_LENGTH = 1800;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final ObjectMapper objectMapper;

    public WebhookDeliveryClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void sendTest(WebhookProvider provider, String webhookUrl) {
        send(provider, webhookUrl, "Nöron test notification");
    }

    public void sendAlert(WebhookProvider provider, String webhookUrl, AlertWebhookOutboxEntity event) {
        String server = event.getServerDisplayName() == null || event.getServerDisplayName().isBlank()
                ? event.getHostname()
                : event.getServerDisplayName();
        if (server == null || server.isBlank()) {
            server = "Bilinmeyen sunucu";
        }
        String eventLabel = switch (event.getEventType()) {
            case OPENED -> "Yeni alarm";
            case ACKNOWLEDGED -> "Alarm onaylandı";
            case RESOLVED -> "Alarm çözüldü";
        };
        String message = eventLabel
                + " · " + event.getSeverity()
                + " · " + server
                + "\n" + event.getAlertTitle()
                + (event.getAlertDescription() == null ? "" : "\n" + event.getAlertDescription());
        send(provider, webhookUrl, truncate(message));
    }

    private void send(WebhookProvider provider, String webhookUrl, String message) {
        URI uri;
        try {
            uri = provider.validateWebhookUrl(webhookUrl);
        } catch (IllegalArgumentException exception) {
            throw new WebhookDeliveryException("INVALID_CONFIGURATION");
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        if (provider == WebhookProvider.DISCORD) {
            payload.put("content", message.replace("@", "@\u200B"));
            payload.put("allowed_mentions", Map.of("parse", List.of()));
        } else {
            payload.put("text", message);
            payload.put("mrkdwn", false);
        }

        String body = objectMapper.writeValueAsString(payload);

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new WebhookDeliveryException("HTTP_" + response.statusCode());
            }
        } catch (IOException exception) {
            throw new WebhookDeliveryException(
                    exception instanceof java.net.http.HttpTimeoutException ? "TIMEOUT" : "CONNECTION_FAILED");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new WebhookDeliveryException("INTERRUPTED");
        }
    }

    private static String truncate(String value) {
        if (value.length() <= MAX_MESSAGE_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_MESSAGE_LENGTH - 1) + "…";
    }
}
