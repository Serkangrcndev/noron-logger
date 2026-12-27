package io.noron.collector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.noron.logs.LogEntryEntity;
import io.noron.logs.LogEntryRepository;
import io.noron.logs.LogLevel;
import io.noron.alerts.AlertEvaluationService;
import io.noron.metrics.MetricSampleEntity;
import io.noron.metrics.MetricSampleRepository;
import io.noron.servers.ServerEntity;
import io.noron.servers.ServerRepository;
import io.noron.servers.ServerStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class CollectorServiceTest {

    private static final String ENROLLMENT_TOKEN = "this-is-a-test-enrollment-token-32";
    private static final Instant NOW = Instant.parse("2026-12-27T07:00:00Z");

    @Mock
    private ServerRepository servers;

    @Mock
    private MetricSampleRepository metrics;

    @Mock
    private LogEntryRepository logs;

    @Mock
    private ProcessSnapshotRepository processes;

    @Mock
    private AlertEvaluationService alertEvaluation;

    private CollectorService service;

    @BeforeEach
    void setUp() {
        service = new CollectorService(
                servers,
                metrics,
                logs,
                processes,
                alertEvaluation,
                Clock.fixed(NOW, ZoneOffset.UTC),
                ENROLLMENT_TOKEN);
    }

    @Test
    void registrationReturnsAgentTokenAndStoresOnlyItsHash() {
        when(servers.findByHostname("node-a")).thenReturn(Optional.empty());

        ServerRegistrationResponse response = service.registerServer(
                "Bearer " + ENROLLMENT_TOKEN,
                new RegisterServerRequest(" NODE-A ", " Node A ", null, " Linux "));

        ArgumentCaptor<ServerEntity> savedServer = ArgumentCaptor.forClass(ServerEntity.class);
        verify(servers).saveAndFlush(savedServer.capture());
        assertEquals("node-a", response.hostname());
        assertEquals("node-a", savedServer.getValue().getHostname());
        assertEquals(CollectorService.hashToken(response.agentToken()), savedServer.getValue().getAgentTokenHash());
        assertFalse(savedServer.getValue().getAgentTokenHash().equals(response.agentToken()));
        assertEquals(ServerStatus.OFFLINE, savedServer.getValue().getStatus());
    }

    @Test
    void registeringTheSameHostnameRotatesItsAgentToken() {
        ServerEntity existing = registeredServer("old-agent-token");
        existing.markOnline(NOW);
        when(servers.findByHostname("node-a")).thenReturn(Optional.of(existing));

        ServerRegistrationResponse response = service.registerServer(
                "Bearer " + ENROLLMENT_TOKEN,
                new RegisterServerRequest("node-a", null, null, null));

        verify(servers).saveAndFlush(existing);
        assertEquals(CollectorService.hashToken(response.agentToken()), existing.getAgentTokenHash());
        assertEquals(ServerStatus.OFFLINE, existing.getStatus());
        assertNull(existing.getLastSeenAt());
    }

    @Test
    void enrollmentIsRejectedWhenTheConfiguredTokenIsTooShort() {
        CollectorService disabledService = new CollectorService(
                servers,
                metrics,
                logs,
                processes,
                alertEvaluation,
                Clock.fixed(NOW, ZoneOffset.UTC),
                "short");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> disabledService.registerServer(
                        "Bearer short",
                        new RegisterServerRequest("node-a", null, null, null)));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    void authenticatedMetricIngestionSavesSampleAndMarksServerOnline() {
        String agentToken = "agent-test-token";
        ServerEntity server = registeredServer(agentToken);
        when(servers.findByAgentTokenHash(CollectorService.hashToken(agentToken))).thenReturn(Optional.of(server));

        service.ingestMetric(
                "Bearer " + agentToken,
                new MetricIngestionRequest(10.0, 20.0, 30.0, null));

        ArgumentCaptor<MetricSampleEntity> savedMetric = ArgumentCaptor.forClass(MetricSampleEntity.class);
        verify(metrics).save(savedMetric.capture());
        assertEquals(server.getId(), savedMetric.getValue().getServerId());
        assertEquals(10.0, savedMetric.getValue().getCpuUsage());
        assertEquals(NOW, savedMetric.getValue().getRecordedAt());
        assertEquals(ServerStatus.ONLINE, server.getStatus());
        assertEquals(NOW, server.getLastSeenAt());
        verify(alertEvaluation).onHeartbeat(server, NOW);
        verify(alertEvaluation).evaluateMetric(server, 10.0, 20.0, 30.0, NOW);
    }

    @Test
    void authenticatedLogBatchUsesTheAgentServerIdentity() {
        String agentToken = "agent-test-token";
        ServerEntity server = registeredServer(agentToken);
        when(servers.findByAgentTokenHash(CollectorService.hashToken(agentToken))).thenReturn(Optional.of(server));

        int acceptedCount = service.ingestLogs(
                "Bearer " + agentToken,
                new LogBatchRequest(List.of(new LogRecordRequest(LogLevel.ERROR, " request failed ", " api ", null, "application"))));

        ArgumentCaptor<List<LogEntryEntity>> savedLogs = ArgumentCaptor.forClass(List.class);
        verify(logs).saveAll(savedLogs.capture());
        assertEquals(1, acceptedCount);
        assertEquals(server.getId(), savedLogs.getValue().getFirst().getServerId());
        assertEquals("node-a", savedLogs.getValue().getFirst().getHostname());
        assertEquals("request failed", savedLogs.getValue().getFirst().getMessage());
        assertEquals(NOW, savedLogs.getValue().getFirst().getOccurredAt());
    }

    @Test
    void authenticatedProcessSnapshotReplacesTheServerSnapshot() {
        String agentToken = "agent-test-token";
        ServerEntity server = registeredServer(agentToken);
        when(servers.findByAgentTokenHash(CollectorService.hashToken(agentToken))).thenReturn(Optional.of(server));
        List<ProcessSnapshotItem> snapshot = List.of(
                new ProcessSnapshotItem(123, "browser", 12.5, 1024, NOW));

        service.ingestProcesses("Bearer " + agentToken, new ProcessSnapshotRequest(snapshot));

        verify(processes).replace(server.getId(), NOW, snapshot);
        assertEquals(ServerStatus.ONLINE, server.getStatus());
        assertEquals(NOW, server.getLastSeenAt());
        verify(alertEvaluation).onHeartbeat(server, NOW);
    }

    @Test
    void invalidAgentTokenCannotIngest() {
        when(servers.findByAgentTokenHash(CollectorService.hashToken("wrong-token"))).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.ingestMetric(
                        "Bearer wrong-token",
                        new MetricIngestionRequest(10.0, 20.0, 30.0, NOW)));

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatusCode());
    }

    private ServerEntity registeredServer(String token) {
        return new ServerEntity(
                UUID.randomUUID(),
                null,
                "node-a",
                null,
                null,
                ServerStatus.OFFLINE,
                null,
                CollectorService.hashToken(token));
    }
}
