package io.noron.alerts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import io.noron.settings.AlertWebhookOutboxService;
import io.noron.settings.WebhookAlertEvent;
import io.noron.servers.ServerEntity;
import io.noron.servers.ServerRepository;
import io.noron.servers.ServerStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
class AlertEvaluationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-27T07:00:00Z");

    @Mock
    private AlertRuleRepository rules;

    @Mock
    private AlertRuleStateRepository states;

    @Mock
    private AlertRepository alerts;

    @Mock
    private ServerRepository servers;

    @Mock
    private AlertWebhookOutboxService webhookOutbox;

    @Mock
    private JdbcTemplate jdbcTemplate;

    private AlertEvaluationService service;
    private ServerEntity server;

    @BeforeEach
    void setUp() {
        service = new AlertEvaluationService(
                rules,
                states,
                alerts,
                servers,
                webhookOutbox,
                jdbcTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC));
        server = new ServerEntity(
                UUID.randomUUID(),
                "Node A",
                "node-a",
                null,
                "Linux",
                ServerStatus.ONLINE,
                NOW,
                "token-hash");

        List<AlertRuleEntity> configuredRules = List.of(
                new AlertRuleEntity(AlertRuleKey.CPU_USAGE, true, 85, AlertSeverity.HIGH, NOW),
                new AlertRuleEntity(AlertRuleKey.MEMORY_USAGE, true, 90, AlertSeverity.HIGH, NOW),
                new AlertRuleEntity(AlertRuleKey.DISK_USAGE, true, 90, AlertSeverity.HIGH, NOW));
        when(rules.findAll()).thenReturn(configuredRules);
        when(alerts.save(any(AlertEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, AlertRuleStateEntity> stateById = Map.of(
                AlertRuleKey.CPU_USAGE.name() + ":" + server.getId(),
                new AlertRuleStateEntity(AlertRuleKey.CPU_USAGE.name() + ":" + server.getId(), AlertRuleKey.CPU_USAGE, server.getId(), false, NOW),
                AlertRuleKey.MEMORY_USAGE.name() + ":" + server.getId(),
                new AlertRuleStateEntity(AlertRuleKey.MEMORY_USAGE.name() + ":" + server.getId(), AlertRuleKey.MEMORY_USAGE, server.getId(), false, NOW),
                AlertRuleKey.DISK_USAGE.name() + ":" + server.getId(),
                new AlertRuleStateEntity(AlertRuleKey.DISK_USAGE.name() + ":" + server.getId(), AlertRuleKey.DISK_USAGE, server.getId(), false, NOW));
        when(states.findByIdForUpdate(anyString())).thenAnswer(invocation ->
                Optional.ofNullable(stateById.get(invocation.getArgument(0))));
    }

    @Test
    void createsOnlyOneAlarmForContinuousThresholdBreachAndResetsAfterRecovery() {
        service.evaluateMetric(server, 92, 40, 35, NOW);
        service.evaluateMetric(server, 94, 40, 35, NOW);

        ArgumentCaptor<AlertEntity> savedAlerts = ArgumentCaptor.forClass(AlertEntity.class);
        verify(alerts, times(1)).save(savedAlerts.capture());
        AlertEntity cpuAlert = savedAlerts.getValue();
        assertEquals(AlertRuleKey.CPU_USAGE, cpuAlert.getRuleKey());
        assertEquals(AlertStatus.ACTIVE, cpuAlert.getStatus());

        when(alerts.findByRuleKeyAndServerIdAndStatusIn(
                AlertRuleKey.CPU_USAGE,
                server.getId(),
                List.of(AlertStatus.ACTIVE, AlertStatus.ACKNOWLEDGED)))
                .thenReturn(List.of(cpuAlert));
        service.evaluateMetric(server, 40, 40, 35, NOW);
        assertEquals(AlertStatus.RESOLVED, cpuAlert.getStatus());

        service.evaluateMetric(server, 90, 40, 35, NOW);
        verify(alerts, times(2)).save(any(AlertEntity.class));
        verify(webhookOutbox, times(2)).enqueue(any(AlertEntity.class), eq(WebhookAlertEvent.OPENED), eq(server));
        verify(webhookOutbox).enqueue(any(AlertEntity.class), eq(WebhookAlertEvent.RESOLVED), eq(server));
    }
}
