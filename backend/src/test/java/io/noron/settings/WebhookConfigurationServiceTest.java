package io.noron.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import io.noron.security.SecurityEventSeverity;
import io.noron.security.SecurityEventService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class WebhookConfigurationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-27T13:00:00Z");

    private NoronSettingsRepository settings;
    private AlertWebhookOutboxRepository outbox;
    private WebhookSecretCipher secretCipher;
    private WebhookDeliveryClient deliveryClient;
    private SecurityEventService securityEvents;
    private WebhookConfigurationService service;

    @BeforeEach
    void setUp() {
        settings = mock(NoronSettingsRepository.class);
        outbox = mock(AlertWebhookOutboxRepository.class);
        secretCipher = mock(WebhookSecretCipher.class);
        deliveryClient = mock(WebhookDeliveryClient.class);
        securityEvents = mock(SecurityEventService.class);
        service = new WebhookConfigurationService(
                settings,
                outbox,
                secretCipher,
                deliveryClient,
                securityEvents,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void requeuesFailedDeliveriesAndAuditsTheRequestedCount() {
        NoronSettingsEntity configuration = mock(NoronSettingsEntity.class);
        when(configuration.isWebhookEnabled()).thenReturn(true);
        when(configuration.getWebhookProvider()).thenReturn(WebhookProvider.SLACK);
        when(configuration.getWebhookUrlEncrypted()).thenReturn("encrypted");
        when(settings.findById((short) 1)).thenReturn(Optional.of(configuration));
        when(secretCipher.isConfigured()).thenReturn(true);
        when(outbox.retryFailed(WebhookDeliveryStatus.PENDING, WebhookDeliveryStatus.FAILED, NOW)).thenReturn(3);

        WebhookRetryResponse response = service.retryFailed("admin");

        assertEquals(3, response.retriedCount());
        assertEquals("3 başarısız bildirim yeniden kuyruğa alındı.", response.message());
        verify(securityEvents).record(
                "WEBHOOK_RETRIES_REQUESTED",
                "admin 3 başarısız webhook bildirimini yeniden kuyruğa aldı.",
                SecurityEventSeverity.INFO);
    }

    @Test
    void doesNotRetryWhenWebhookDeliveryIsDisabled() {
        NoronSettingsEntity configuration = mock(NoronSettingsEntity.class);
        when(configuration.isWebhookEnabled()).thenReturn(false);
        when(settings.findById((short) 1)).thenReturn(Optional.of(configuration));

        assertThrows(ResponseStatusException.class, () -> service.retryFailed("admin"));
    }
}
