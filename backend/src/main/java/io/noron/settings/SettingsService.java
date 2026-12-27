package io.noron.settings;

import java.time.Clock;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.noron.alerts.AlertRuleEntity;
import io.noron.alerts.AlertRuleKey;
import io.noron.alerts.AlertRuleRepository;
import io.noron.alerts.AlertRepository;
import io.noron.alerts.AlertRuleStateRepository;
import io.noron.alerts.AlertStatus;
import io.noron.security.SecurityEventSeverity;
import io.noron.security.SecurityEventService;
import io.noron.servers.ServerEntity;
import io.noron.servers.ServerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettingsService {

    private static final Set<AlertRuleKey> ALL_RULES = Set.of(AlertRuleKey.values());
    private static final List<AlertStatus> OPEN_ALERT_STATUSES = List.of(AlertStatus.ACTIVE, AlertStatus.ACKNOWLEDGED);

    private final AlertRuleRepository alertRules;
    private final AlertRuleStateRepository alertStates;
    private final AlertRepository alerts;
    private final NoronSettingsRepository settings;
    private final ServerRepository servers;
    private final AlertWebhookOutboxService webhookOutbox;
    private final SecurityEventService securityEvents;
    private final Clock clock;

    public SettingsService(
            AlertRuleRepository alertRules,
            AlertRuleStateRepository alertStates,
            AlertRepository alerts,
            NoronSettingsRepository settings,
            ServerRepository servers,
            AlertWebhookOutboxService webhookOutbox,
            SecurityEventService securityEvents,
            Clock clock) {
        this.alertRules = alertRules;
        this.alertStates = alertStates;
        this.alerts = alerts;
        this.settings = settings;
        this.servers = servers;
        this.webhookOutbox = webhookOutbox;
        this.securityEvents = securityEvents;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AppSettingsResponse get() {
        NoronSettingsEntity appSettings = settings.findById((short) 1)
                .orElseThrow(() -> new IllegalStateException("Uygulama ayarları bulunamadı."));
        List<AlertRuleSettingResponse> ruleResponses = alertRules.findAll().stream()
                .map(SettingsService::toResponse)
                .toList();
        return new AppSettingsResponse(
                ruleResponses,
                appSettings.isInAppNotificationsEnabled(),
                appSettings.getNotificationMinimumSeverity(),
                appSettings.getUpdatedAt());
    }

    @Transactional
    public AppSettingsResponse update(AppSettingsUpdateRequest request, String actorUsername) {
        Map<AlertRuleKey, AlertRuleUpdateRequest> requestedRules = new EnumMap<>(AlertRuleKey.class);
        for (AlertRuleUpdateRequest rule : request.alertRules()) {
            if (requestedRules.putIfAbsent(rule.ruleKey(), rule) != null) {
                throw new IllegalArgumentException("Her alarm kuralı yalnızca bir kez gönderilmelidir.");
            }
            validateThreshold(rule);
        }
        if (!requestedRules.keySet().equals(ALL_RULES)) {
            throw new IllegalArgumentException("CPU, bellek, disk ve çevrimdışı kurallarının tamamı gereklidir.");
        }

        var now = clock.instant();
        List<AlertRuleEntity> existingRules = alertRules.findAll();
        for (AlertRuleEntity existing : existingRules) {
            AlertRuleUpdateRequest update = requestedRules.get(existing.getRuleKey());
            if (existing.isEnabled() && !update.enabled()) {
                alertStates.findAllByRuleKeyAndFiringTrue(existing.getRuleKey())
                        .forEach(state -> state.setFiring(false, now));
                alertStates.flush();
                alerts.findByRuleKeyAndStatusIn(existing.getRuleKey(), OPEN_ALERT_STATUSES)
                        .forEach(alert -> {
                            if (alert.resolve("SYSTEM", now)) {
                                ServerEntity server = alert.getServerId() == null
                                        ? null
                                        : servers.findById(alert.getServerId()).orElse(null);
                                webhookOutbox.enqueue(alert, WebhookAlertEvent.RESOLVED, server);
                            }
                        });
            }
            existing.update(update.enabled(), update.thresholdValue(), update.severity(), now);
        }
        alertRules.saveAll(existingRules);

        NoronSettingsEntity appSettings = settings.findById((short) 1)
                .orElseThrow(() -> new IllegalStateException("Uygulama ayarları bulunamadı."));
        appSettings.updateNotifications(
                request.inAppNotificationsEnabled(),
                request.notificationMinimumSeverity(),
                now);
        settings.save(appSettings);
        securityEvents.record(
                "SETTINGS_UPDATED",
                actorUsername + " alarm kurallarını veya bildirim tercihlerini güncelledi.",
                SecurityEventSeverity.INFO);
        return get();
    }

    private static void validateThreshold(AlertRuleUpdateRequest rule) {
        if (rule.ruleKey() == AlertRuleKey.SERVER_OFFLINE) {
            if (rule.thresholdValue() < 15 || rule.thresholdValue() > 3600) {
                throw new IllegalArgumentException("Çevrimdışı eşiği 15 ile 3600 saniye arasında olmalıdır.");
            }
        } else if (rule.thresholdValue() < 1 || rule.thresholdValue() > 100) {
            throw new IllegalArgumentException("CPU, bellek ve disk eşikleri 1 ile 100 arasında olmalıdır.");
        }
    }

    private static AlertRuleSettingResponse toResponse(AlertRuleEntity rule) {
        return new AlertRuleSettingResponse(
                rule.getRuleKey(),
                rule.isEnabled(),
                rule.getThresholdValue(),
                rule.getSeverity(),
                rule.getUpdatedAt());
    }
}
