package io.noron.collector;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import io.noron.alerts.AlertEvaluationService;
import io.noron.logs.LogEntryEntity;
import io.noron.logs.LogEntryRepository;
import io.noron.metrics.MetricSampleEntity;
import io.noron.metrics.MetricSampleRepository;
import io.noron.servers.ServerEntity;
import io.noron.servers.ServerRepository;
import io.noron.servers.ServerStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CollectorService {

    private static final int TOKEN_BYTES = 32;
    private static final int MIN_ENROLLMENT_TOKEN_BYTES = 32;
    private static final Base64.Encoder TOKEN_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final ServerRepository servers;
    private final MetricSampleRepository metrics;
    private final LogEntryRepository logs;
    private final ProcessSnapshotRepository processes;
    private final AlertEvaluationService alertEvaluation;
    private final Clock clock;
    private final String enrollmentToken;
    private final SecureRandom secureRandom = new SecureRandom();

    public CollectorService(
            ServerRepository servers,
            MetricSampleRepository metrics,
            LogEntryRepository logs,
            ProcessSnapshotRepository processes,
            AlertEvaluationService alertEvaluation,
            Clock clock,
            @Value("${noron.collector.enrollment-token:}") String enrollmentToken) {
        this.servers = servers;
        this.metrics = metrics;
        this.logs = logs;
        this.processes = processes;
        this.alertEvaluation = alertEvaluation;
        this.clock = clock;
        this.enrollmentToken = enrollmentToken;
    }

    @Transactional
    public ServerRegistrationResponse registerServer(String authorization, RegisterServerRequest request) {
        String suppliedToken = bearerToken(authorization);
        byte[] expected = enrollmentToken.getBytes(StandardCharsets.UTF_8);
        if (expected.length < MIN_ENROLLMENT_TOKEN_BYTES) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Collector enrollment is disabled; configure a token with at least 32 characters.");
        }
        if (!MessageDigest.isEqual(expected, suppliedToken.getBytes(StandardCharsets.UTF_8))) {
            throw unauthorized();
        }

        String hostname = request.hostname().trim().toLowerCase(Locale.ROOT);
        String agentToken = generateAgentToken();
        String agentTokenHash = hashToken(agentToken);
        Optional<ServerEntity> existing = servers.findByHostname(hostname);
        ServerEntity server;
        if (existing.isPresent()) {
            server = existing.get();
            server.rotateAgentToken(agentTokenHash);
        } else {
            server = new ServerEntity(
                    UUID.randomUUID(),
                    normalizeOptional(request.displayName()),
                    hostname,
                    normalizeOptional(request.ipAddress()),
                    normalizeOptional(request.operatingSystem()),
                    ServerStatus.OFFLINE,
                    null,
                    agentTokenHash);
        }
        try {
            servers.saveAndFlush(server);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Sunucu kaydı çakıştı; yeniden deneyin.", exception);
        }
        return new ServerRegistrationResponse(server.getId(), hostname, agentToken);
    }

    @Transactional
    public void ingestMetric(String authorization, MetricIngestionRequest request) {
        ServerEntity server = authenticate(authorization);
        Instant receivedAt = clock.instant();
        markOnline(server, receivedAt);
        servers.save(server);

        metrics.save(new MetricSampleEntity(
                UUID.randomUUID(),
                server.getId(),
                request.cpuUsage(),
                request.memoryUsage(),
                request.diskUsage(),
                request.recordedAt() == null ? receivedAt : request.recordedAt()));
        alertEvaluation.evaluateMetric(server, request.cpuUsage(), request.memoryUsage(), request.diskUsage(), receivedAt);
    }

    @Transactional
    public int ingestLogs(String authorization, LogBatchRequest request) {
        ServerEntity server = authenticate(authorization);
        Instant receivedAt = clock.instant();
        markOnline(server, receivedAt);
        servers.save(server);

        List<LogEntryEntity> entries = request.logs().stream()
                .map(log -> new LogEntryEntity(
                        UUID.randomUUID(),
                        log.occurredAt() == null ? receivedAt : log.occurredAt(),
                        log.level(),
                        normalizeOptional(log.source()),
                        normalizeOptional(log.serviceName()),
                        server.getId(),
                        server.getHostname(),
                        log.message().trim()))
                .toList();
        logs.saveAll(entries);
        return entries.size();
    }

    @Transactional
    public void ingestProcesses(String authorization, ProcessSnapshotRequest request) {
        ServerEntity server = authenticate(authorization);
        Instant receivedAt = clock.instant();
        markOnline(server, receivedAt);
        servers.save(server);

        long distinctProcessIds = request.processes().stream()
                .map(ProcessSnapshotItem::processId)
                .distinct()
                .count();
        if (distinctProcessIds != request.processes().size()) {
            throw new IllegalArgumentException("Süreç kimlikleri aynı anlık görüntüde benzersiz olmalıdır.");
        }
        processes.replace(server.getId(), receivedAt, request.processes());
    }

    static String hashToken(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available.", exception);
        }
    }

    private ServerEntity authenticate(String authorization) {
        String token = bearerToken(authorization);
        return servers.findByAgentTokenHash(hashToken(token))
                .orElseThrow(CollectorService::unauthorized);
    }

    private void markOnline(ServerEntity server, Instant receivedAt) {
        server.markOnline(receivedAt);
        alertEvaluation.onHeartbeat(server, receivedAt);
    }

    private String generateAgentToken() {
        byte[] tokenBytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(tokenBytes);
        return TOKEN_ENCODER.encodeToString(tokenBytes);
    }

    private static String bearerToken(String authorization) {
        if (authorization == null
                || authorization.length() <= 7
                || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw unauthorized();
        }
        String token = authorization.substring(7).trim();
        if (token.isEmpty() || token.chars().anyMatch(Character::isWhitespace)) {
            throw unauthorized();
        }
        return token;
    }

    private static String normalizeOptional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Geçersiz collector kimlik bilgisi.");
    }
}
