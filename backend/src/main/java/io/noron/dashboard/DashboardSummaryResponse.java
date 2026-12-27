package io.noron.dashboard;

import java.time.Instant;

public record DashboardSummaryResponse(
        long totalServers,
        long onlineServers,
        long offlineServers,
        long activeAlerts,
        long criticalAlerts,
        long totalLogs,
        long errorLogs,
        long warningLogs,
        long infoLogs,
        Double averageCpu,
        Double averageMemory,
        Instant generatedAt) {
}
