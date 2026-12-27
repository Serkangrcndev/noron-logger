package io.noron.dashboard;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import io.noron.alerts.AlertRepository;
import io.noron.alerts.AlertSeverity;
import io.noron.alerts.AlertStatus;
import io.noron.common.TimeRange;
import io.noron.logs.LogEntryRepository;
import io.noron.logs.LogLevel;
import io.noron.metrics.MetricSampleRepository;
import io.noron.servers.ServerRepository;
import io.noron.servers.ServerStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardService {

    private final ServerRepository servers;
    private final AlertRepository alerts;
    private final LogEntryRepository logs;
    private final MetricSampleRepository metrics;
    private final Clock clock;

    public DashboardService(
            ServerRepository servers,
            AlertRepository alerts,
            LogEntryRepository logs,
            MetricSampleRepository metrics,
            Clock clock) {
        this.servers = servers;
        this.alerts = alerts;
        this.logs = logs;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public DashboardSummaryResponse summary(String range) {
        Instant since = TimeRange.since(range, clock);
        long online = servers.countByStatus(ServerStatus.ONLINE);
        long offline = servers.countByStatus(ServerStatus.OFFLINE);
        return new DashboardSummaryResponse(
                online + offline,
                online,
                offline,
                alerts.countByStatus(AlertStatus.ACTIVE),
                alerts.countByStatusAndSeverity(AlertStatus.ACTIVE, AlertSeverity.CRITICAL),
                logs.countByOccurredAtAfter(since),
                logs.countByOccurredAtAfterAndLevelIn(since, List.of(LogLevel.ERROR, LogLevel.FATAL)),
                logs.countByOccurredAtAfterAndLevel(since, LogLevel.WARN),
                logs.countByOccurredAtAfterAndLevel(since, LogLevel.INFO),
                metrics.averageCpuSince(since),
                metrics.averageMemorySince(since),
                clock.instant());
    }

    @Transactional(readOnly = true)
    public List<MetricPointResponse> metrics(String range) {
        Duration duration = TimeRange.duration(range);
        Instant since = clock.instant().minus(duration);
        long bucketSeconds = Math.max(1, (duration.toSeconds() + 999) / 1000);
        return metrics.findBucketsSince(since, bucketSeconds).stream()
                .map(bucket -> new MetricPointResponse(
                        Instant.ofEpochSecond(bucket.getBucketEpochSeconds().longValue()),
                        bucket.getCpuUsage(),
                        bucket.getMemoryUsage(),
                        bucket.getDiskUsage()))
                .toList();
    }
}
