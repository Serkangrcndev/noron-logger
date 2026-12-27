package io.noron.retention;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class DataRetentionService {

    private static final System.Logger LOGGER = System.getLogger(DataRetentionService.class.getName());
    private static final int DELETE_BATCH_SIZE = 5_000;
    private static final int MAX_BATCHES_PER_TABLE = 20;

    private static final String DELETE_EXPIRED_METRICS = """
            with expired_rows as (
                select id
                from metric_samples
                where recorded_at < ?
                order by recorded_at
                limit ?
                for update skip locked
            )
            delete from metric_samples target
            using expired_rows
            where target.id = expired_rows.id
            """;

    private static final String DELETE_EXPIRED_LOGS = """
            with expired_rows as (
                select id
                from log_entries
                where occurred_at < ?
                order by occurred_at
                limit ?
                for update skip locked
            )
            delete from log_entries target
            using expired_rows
            where target.id = expired_rows.id
            """;

    private static final String DELETE_EXPIRED_SECURITY_EVENTS = """
            with expired_rows as (
                select id
                from security_events
                where occurred_at < ?
                order by occurred_at
                limit ?
                for update skip locked
            )
            delete from security_events target
            using expired_rows
            where target.id = expired_rows.id
            """;

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;
    private final int metricRetentionDays;
    private final int logRetentionDays;
    private final int securityEventRetentionDays;

    public DataRetentionService(
            JdbcTemplate jdbcTemplate,
            Clock clock,
            @Value("${noron.retention.metric-days:90}") int metricRetentionDays,
            @Value("${noron.retention.log-days:180}") int logRetentionDays,
            @Value("${noron.retention.security-event-days:365}") int securityEventRetentionDays) {
        if (metricRetentionDays < 1 || logRetentionDays < 1 || securityEventRetentionDays < 1) {
            throw new IllegalArgumentException("Nöron retention periods must be at least one day.");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
        this.metricRetentionDays = metricRetentionDays;
        this.logRetentionDays = logRetentionDays;
        this.securityEventRetentionDays = securityEventRetentionDays;
    }

    @Scheduled(
            fixedDelayString = "${noron.retention.cleanup-interval-ms:900000}",
            initialDelayString = "${noron.retention.initial-delay-ms:60000}")
    void purgeExpiredData() {
        Instant now = clock.instant();
        int deletedMetrics = deleteExpiredRows(
                DELETE_EXPIRED_METRICS, now.minus(Duration.ofDays(metricRetentionDays)));
        int deletedLogs = deleteExpiredRows(
                DELETE_EXPIRED_LOGS, now.minus(Duration.ofDays(logRetentionDays)));
        int deletedSecurityEvents = deleteExpiredRows(
                DELETE_EXPIRED_SECURITY_EVENTS, now.minus(Duration.ofDays(securityEventRetentionDays)));

        if (deletedMetrics + deletedLogs + deletedSecurityEvents > 0) {
            LOGGER.log(
                    System.Logger.Level.INFO,
                    "Data retention removed {0} metric samples, {1} logs, and {2} security events.",
                    deletedMetrics,
                    deletedLogs,
                    deletedSecurityEvents);
        }
    }

    private int deleteExpiredRows(String query, Instant cutoff) {
        int deletedTotal = 0;
        for (int batch = 0; batch < MAX_BATCHES_PER_TABLE; batch++) {
            int deleted = jdbcTemplate.update(
                    query,
                    Timestamp.from(cutoff),
                    DELETE_BATCH_SIZE);
            deletedTotal += deleted;
            if (deleted < DELETE_BATCH_SIZE) {
                break;
            }
        }
        return deletedTotal;
    }
}
