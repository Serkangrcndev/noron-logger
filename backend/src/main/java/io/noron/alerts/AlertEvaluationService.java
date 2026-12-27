package io.noron.alerts;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import io.noron.settings.AlertWebhookOutboxService;
import io.noron.settings.WebhookAlertEvent;
import io.noron.servers.ServerEntity;
import io.noron.servers.ServerRepository;
import io.noron.servers.ServerStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AlertEvaluationService {

    private static final List<AlertStatus> OPEN_STATUSES = List.of(AlertStatus.ACTIVE, AlertStatus.ACKNOWLEDGED);
    private static final Map<AlertRuleKey, String> TITLES = Map.of(
            AlertRuleKey.CPU_USAGE, "CPU kullanımı eşiği aştı",
            AlertRuleKey.MEMORY_USAGE, "Bellek kullanımı eşiği aştı",
            AlertRuleKey.DISK_USAGE, "Disk kullanımı eşiği aştı",
            AlertRuleKey.SERVER_OFFLINE, "Sunucu çevrimdışı");

    private final AlertRuleRepository rules;
    private final AlertRuleStateRepository states;
    private final AlertRepository alerts;
    private final ServerRepository servers;
    private final AlertWebhookOutboxService webhookOutbox;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public AlertEvaluationService(
            AlertRuleRepository rules,
            AlertRuleStateRepository states,
            AlertRepository alerts,
            ServerRepository servers,
            AlertWebhookOutboxService webhookOutbox,
            JdbcTemplate jdbcTemplate,
            Clock clock) {
        this.rules = rules;
        this.states = states;
        this.alerts = alerts;
        this.servers = servers;
        this.webhookOutbox = webhookOutbox;
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    @Transactional
    public void evaluateMetric(ServerEntity server, double cpu, double memory, double disk, Instant occurredAt) {
        Map<AlertRuleKey, AlertRuleEntity> currentRules = new EnumMap<>(AlertRuleKey.class);
        rules.findAll().forEach(rule -> currentRules.put(rule.getRuleKey(), rule));
        evaluateMetricRule(server, currentRules.get(AlertRuleKey.CPU_USAGE), cpu, occurredAt);
        evaluateMetricRule(server, currentRules.get(AlertRuleKey.MEMORY_USAGE), memory, occurredAt);
        evaluateMetricRule(server, currentRules.get(AlertRuleKey.DISK_USAGE), disk, occurredAt);
    }

    @Transactional
    public void onHeartbeat(ServerEntity server, Instant now) {
        AlertRuleEntity offlineRule = requiredRule(AlertRuleKey.SERVER_OFFLINE);
        transition(server, offlineRule, false, 0, now);
    }

    @Scheduled(fixedDelayString = "${noron.alerts.offline-scan-ms:10000}")
    @Transactional
    public void scanOfflineServers() {
        Instant now = clock.instant();
        AlertRuleEntity offlineRule = requiredRule(AlertRuleKey.SERVER_OFFLINE);
        Instant cutoff = now.minusSeconds(offlineRule.getThresholdValue());
        for (ServerEntity server : servers.findAll()) {
            Instant lastSeen = server.getLastSeenAt();
            if (lastSeen == null) continue;

            boolean stale = server.getStatus() == ServerStatus.OFFLINE || lastSeen.isBefore(cutoff);
            if (stale && server.getStatus() == ServerStatus.ONLINE) {
                server.markOffline();
                servers.save(server);
            }
            transition(server, offlineRule, stale, offlineRule.getThresholdValue(), now);
        }
    }

    private void evaluateMetricRule(ServerEntity server, AlertRuleEntity rule, double value, Instant now) {
        if (rule == null) throw new IllegalStateException("Alarm kuralı eksik.");
        transition(server, rule, value >= rule.getThresholdValue(), value, now);
    }

    private void transition(ServerEntity server, AlertRuleEntity rule, boolean condition, double value, Instant now) {
        String stateId = rule.getRuleKey().name() + ":" + server.getId();
        jdbcTemplate.update("""
                insert into alert_rule_state (state_id, rule_key, server_id, is_firing, updated_at)
                values (?, ?, ?, false, ?)
                on conflict (state_id) do nothing
                """, stateId, rule.getRuleKey().name(), server.getId(), Timestamp.from(now));
        AlertRuleStateEntity state = states.findByIdForUpdate(stateId)
                .orElseThrow(() -> new IllegalStateException("Alarm kuralı durumu oluşturulamadı."));
        boolean shouldFire = rule.isEnabled() && condition;

        if (shouldFire && !state.isFiring()) {
            AlertEntity alert = alerts.save(new AlertEntity(
                    UUID.randomUUID(),
                    TITLES.get(rule.getRuleKey()),
                    description(server, rule, value),
                    rule.getSeverity(),
                    AlertStatus.ACTIVE,
                    server.getId(),
                    rule.getRuleKey(),
                    now,
                    now));
            webhookOutbox.enqueue(alert, WebhookAlertEvent.OPENED, server);
            state.setFiring(true, now);
        } else if (!shouldFire && state.isFiring()) {
            alerts.findByRuleKeyAndServerIdAndStatusIn(rule.getRuleKey(), server.getId(), OPEN_STATUSES)
                    .forEach(alert -> {
                        if (alert.resolve("SYSTEM", now)) {
                            webhookOutbox.enqueue(alert, WebhookAlertEvent.RESOLVED, server);
                        }
                    });
            state.setFiring(false, now);
        }
    }

    private AlertRuleEntity requiredRule(AlertRuleKey key) {
        return rules.findById(key).orElseThrow(() -> new IllegalStateException("Alarm kuralı eksik: " + key));
    }

    private static String description(ServerEntity server, AlertRuleEntity rule, double value) {
        if (rule.getRuleKey() == AlertRuleKey.SERVER_OFFLINE) {
            return server.getHostname() + " " + rule.getThresholdValue() + " saniyeden uzun süredir veri göndermiyor.";
        }
        String metric = switch (rule.getRuleKey()) {
            case CPU_USAGE -> "CPU";
            case MEMORY_USAGE -> "Bellek";
            case DISK_USAGE -> "Disk";
            case SERVER_OFFLINE -> throw new IllegalStateException("Beklenmeyen alarm kuralı.");
        };
        return String.format(
                Locale.ROOT,
                "%s üzerinde %s kullanımı %.1f%% oldu; eşik %d%%.",
                server.getHostname(),
                metric,
                value,
                rule.getThresholdValue());
    }
}
