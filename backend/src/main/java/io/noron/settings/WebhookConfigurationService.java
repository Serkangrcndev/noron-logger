package io.noron.settings;

import java.time.Clock;

import io.noron.security.SecurityEventSeverity;
import io.noron.security.SecurityEventService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class WebhookConfigurationService {

    private final NoronSettingsRepository settings;
    private final AlertWebhookOutboxRepository outbox;
    private final WebhookSecretCipher secretCipher;
    private final WebhookDeliveryClient deliveryClient;
    private final SecurityEventService securityEvents;
    private final Clock clock;

    public WebhookConfigurationService(
            NoronSettingsRepository settings,
            AlertWebhookOutboxRepository outbox,
            WebhookSecretCipher secretCipher,
            WebhookDeliveryClient deliveryClient,
            SecurityEventService securityEvents,
            Clock clock) {
        this.settings = settings;
        this.outbox = outbox;
        this.secretCipher = secretCipher;
        this.deliveryClient = deliveryClient;
        this.securityEvents = securityEvents;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public WebhookSettingsResponse get() {
        NoronSettingsEntity configuration = currentSettings();
        var latest = outbox.findTop1ByOrderByCreatedAtDesc().orElse(null);
        return new WebhookSettingsResponse(
                configuration.isWebhookEnabled(),
                configuration.getWebhookProvider(),
                configuration.getWebhookUrlEncrypted() != null,
                secretCipher.isConfigured(),
                outbox.countByDeliveryStatus(WebhookDeliveryStatus.PENDING),
                outbox.countByDeliveryStatus(WebhookDeliveryStatus.FAILED),
                latest == null ? null : latest.getDeliveryStatus(),
                latest == null ? null : latest.getLastError(),
                latest == null ? null : latest.getDeliveredAt());
    }

    @Transactional
    public WebhookSettingsResponse update(WebhookConfigurationRequest request, String actorUsername) {
        NoronSettingsEntity configuration = currentSettings();
        boolean clearUrl = Boolean.TRUE.equals(request.clearWebhookUrl());
        boolean enabled = request.enabled();
        String submittedUrl = request.webhookUrl();
        boolean hasSubmittedUrl = submittedUrl != null && !submittedUrl.isBlank();
        WebhookProvider provider = request.provider() == null
                ? configuration.getWebhookProvider()
                : request.provider();
        String encryptedUrl = configuration.getWebhookUrlEncrypted();

        if (clearUrl) {
            if (enabled || hasSubmittedUrl) {
                throw new IllegalArgumentException("Webhook adresi silinirken bildirimler kapalı olmalı ve yeni adres gönderilmemelidir.");
            }
            provider = null;
            encryptedUrl = null;
        } else if (hasSubmittedUrl) {
            if (request.provider() == null) {
                throw new IllegalArgumentException("Webhook adresiyle birlikte sağlayıcı seçilmelidir.");
            }
            request.provider().validateWebhookUrl(submittedUrl);
            if (!secretCipher.isConfigured()) {
                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Webhook adresini kaydetmek için NORON_WEBHOOK_ENCRYPTION_KEY tanımlanmalıdır.");
            }
            provider = request.provider();
            encryptedUrl = secretCipher.encrypt(submittedUrl.trim());
        } else if (encryptedUrl != null
                && request.provider() != null
                && request.provider() != configuration.getWebhookProvider()) {
            throw new IllegalArgumentException("Sağlayıcı değiştirilirken yeni webhook adresi girilmelidir.");
        }

        if (enabled && (!secretCipher.isConfigured() || provider == null || encryptedUrl == null)) {
            throw new IllegalArgumentException("Bildirimleri etkinleştirmek için şifreleme anahtarı ve webhook adresi gereklidir.");
        }
        configuration.updateWebhook(enabled, provider, encryptedUrl, clock.instant());
        securityEvents.record(
                "WEBHOOK_SETTINGS_UPDATED",
                actorUsername + " webhook bildirim ayarlarını güncelledi.",
                SecurityEventSeverity.INFO);
        return get();
    }

    @Transactional
    public WebhookTestResponse sendTest(String actorUsername) {
        NoronSettingsEntity configuration = currentSettings();
        if (configuration.getWebhookProvider() == null || configuration.getWebhookUrlEncrypted() == null) {
            throw new IllegalArgumentException("Önce webhook sağlayıcısı ve adresi kaydedilmelidir.");
        }
        if (!secretCipher.isConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Webhook testi için NORON_WEBHOOK_ENCRYPTION_KEY tanımlanmalıdır.");
        }

        try {
            deliveryClient.sendTest(
                    configuration.getWebhookProvider(),
                    secretCipher.decrypt(configuration.getWebhookUrlEncrypted()));
        } catch (WebhookDeliveryException exception) {
            securityEvents.recordWebhookTestFailure(
                    actorUsername + " webhook bağlantı testini başarısız tamamladı (" + exception.getErrorCode() + ").");
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Webhook sağlayıcısına test bildirimi gönderilemedi.");
        }
        securityEvents.record(
                "WEBHOOK_TEST_SENT",
                actorUsername + " webhook bağlantı testini başarıyla tamamladı.",
                SecurityEventSeverity.INFO);
        return new WebhookTestResponse(true, "Test bildirimi gönderildi.");
    }

    @Transactional
    public WebhookRetryResponse retryFailed(String actorUsername) {
        NoronSettingsEntity configuration = currentSettings();
        if (!configuration.isWebhookEnabled()
                || configuration.getWebhookProvider() == null
                || configuration.getWebhookUrlEncrypted() == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Başarısız bildirimleri yeniden denemeden önce webhook etkinleştirilmelidir.");
        }
        if (!secretCipher.isConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Yeniden deneme için NORON_WEBHOOK_ENCRYPTION_KEY tanımlanmalıdır.");
        }

        int retriedCount = outbox.retryFailed(
                WebhookDeliveryStatus.PENDING,
                WebhookDeliveryStatus.FAILED,
                clock.instant());
        if (retriedCount > 0) {
            securityEvents.record(
                    "WEBHOOK_RETRIES_REQUESTED",
                    actorUsername + " " + retriedCount + " başarısız webhook bildirimini yeniden kuyruğa aldı.",
                    SecurityEventSeverity.INFO);
        }
        String message = retriedCount == 0
                ? "Yeniden denenecek başarısız bildirim bulunamadı."
                : retriedCount + " başarısız bildirim yeniden kuyruğa alındı.";
        return new WebhookRetryResponse(retriedCount, message);
    }

    private NoronSettingsEntity currentSettings() {
        return settings.findById((short) 1)
                .orElseThrow(() -> new IllegalStateException("Uygulama ayarları bulunamadı."));
    }
}
