package io.noron.alerts;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import io.noron.security.SecurityEventSeverity;
import io.noron.security.SecurityEventService;
import io.noron.settings.AlertWebhookOutboxService;
import io.noron.settings.WebhookAlertEvent;
import io.noron.servers.ServerEntity;
import io.noron.servers.ServerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AlertService {

    private final AlertRepository alerts;
    private final ServerRepository servers;
    private final SecurityEventService securityEvents;
    private final AlertWebhookOutboxService webhookOutbox;
    private final Clock clock;

    public AlertService(
            AlertRepository alerts,
            ServerRepository servers,
            SecurityEventService securityEvents,
            AlertWebhookOutboxService webhookOutbox,
            Clock clock) {
        this.alerts = alerts;
        this.servers = servers;
        this.securityEvents = securityEvents;
        this.webhookOutbox = webhookOutbox;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<AlertResponse> list(int limit, AlertStatus status) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("limit 1 ile 100 arasında olmalıdır.");
        }
        List<AlertEntity> results = status == null
                ? alerts.findTop100ByOrderByOccurredAtDesc()
                : alerts.findTop100ByStatusOrderByOccurredAtDesc(status);

        return results.stream().limit(limit).map(alert -> {
            ServerEntity server = alert.getServerId() == null
                    ? null
                    : servers.findById(alert.getServerId()).orElse(null);
            return toResponse(alert, server);
        }).toList();
    }

    @Transactional
    public AlertResponse acknowledge(UUID id, String username) {
        AlertEntity alert = alerts.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Alarm bulunamadı."));
        if (alert.getStatus() == AlertStatus.RESOLVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Çözülmüş alarm onaylanamaz.");
        }
        ServerEntity server = alert.getServerId() == null
                ? null
                : servers.findById(alert.getServerId()).orElse(null);
        if (alert.acknowledge(username, clock.instant())) {
            securityEvents.record("ALERT_ACKNOWLEDGED", username + " alarmı onayladı: " + alert.getTitle(), SecurityEventSeverity.INFO);
            webhookOutbox.enqueue(alert, WebhookAlertEvent.ACKNOWLEDGED, server);
        }
        return toResponse(alert, server);
    }

    @Transactional
    public AlertResponse resolve(UUID id, String username) {
        AlertEntity alert = alerts.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Alarm bulunamadı."));
        ServerEntity server = alert.getServerId() == null
                ? null
                : servers.findById(alert.getServerId()).orElse(null);
        if (alert.resolve(username, clock.instant())) {
            securityEvents.record("ALERT_RESOLVED", username + " alarmı çözüldü olarak işaretledi: " + alert.getTitle(), SecurityEventSeverity.INFO);
            webhookOutbox.enqueue(alert, WebhookAlertEvent.RESOLVED, server);
        }
        return toResponse(alert, server);
    }

    private static AlertResponse toResponse(AlertEntity alert, ServerEntity server) {
        return new AlertResponse(
                alert.getId(),
                alert.getTitle(),
                alert.getDescription(),
                alert.getSeverity(),
                alert.getStatus(),
                server == null ? null : server.getDisplayName(),
                server == null ? null : server.getHostname(),
                alert.getOccurredAt(),
                alert.getRuleKey() == null ? null : alert.getRuleKey().name(),
                alert.getAcknowledgedBy(),
                alert.getResolvedBy(),
                alert.getUpdatedAt());
    }
}
