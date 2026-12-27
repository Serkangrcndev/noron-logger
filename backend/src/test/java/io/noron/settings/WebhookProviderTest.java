package io.noron.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class WebhookProviderTest {

    @Test
    void acceptsOnlyProviderSpecificHttpsWebhookUrls() {
        assertEquals(
                "https://discord.com/api/webhooks/123/secret",
                WebhookProvider.DISCORD.validateWebhookUrl("https://discord.com/api/webhooks/123/secret").toString());
        assertEquals(
                "https://hooks.slack.com/services/T000/B000/secret",
                WebhookProvider.SLACK.validateWebhookUrl("https://hooks.slack.com/services/T000/B000/secret").toString());
    }

    @Test
    void rejectsNonHttpsAndUntrustedHosts() {
        assertThrows(IllegalArgumentException.class,
                () -> WebhookProvider.DISCORD.validateWebhookUrl("http://discord.com/api/webhooks/123/secret"));
        assertThrows(IllegalArgumentException.class,
                () -> WebhookProvider.SLACK.validateWebhookUrl("https://example.com/services/T000/B000/secret"));
        assertThrows(IllegalArgumentException.class,
                () -> WebhookProvider.DISCORD.validateWebhookUrl("https://127.0.0.1/api/webhooks/123/secret"));
    }

    @Test
    void rejectsUrlsWithQueryOrCustomPort() {
        assertThrows(IllegalArgumentException.class,
                () -> WebhookProvider.DISCORD.validateWebhookUrl("https://discord.com:8443/api/webhooks/123/secret"));
        assertThrows(IllegalArgumentException.class,
                () -> WebhookProvider.SLACK.validateWebhookUrl("https://hooks.slack.com/services/T/B/token?x=1"));
    }
}
